package tz.com.microfinace.groups.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.groups.entities.*;
import tz.com.microfinace.groups.repositories.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * VSLA cycles (BP-71, FR-GRP-07). Members buy shares, pay into the social fund and borrow from the group's box at
 * its service charge; the app keeps each member's ledger. At the end of the cycle the box, less the social fund
 * which carries over, is shared out: its value divided by all shares gives the share value, and each member gets
 * shares times that value. Every loan must be repaid first. Proposed by the officer, approved by someone else.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VslaService {
    private static final Set<VslaEntry.Kind> NOT_CASH = EnumSet.of(VslaEntry.Kind.SERVICE_CHARGE);

    private final GroupService groups;
    private final GroupMemberRepository memberRepository;
    private final VslaCycleRepository cycleRepository;
    private final VslaEntryRepository entryRepository;
    private final CustomerGroupRepository groupRepository;

    public record CycleRequest(BigDecimal sharePrice, Integer minShares, Integer maxShares, BigDecimal socialFundPerMeeting, BigDecimal serviceChargePercent,
                               Integer loanMultiple, LocalDate startDate, LocalDate endDate) {
    }

    public record MemberPosition(UUID customerId, String name, int shares, BigDecimal saved, BigDecimal loanBalance, BigDecimal socialPaid, BigDecimal fines,
                                 BigDecimal payout) {
    }

    public record Ledger(VslaCycle cycle, BigDecimal boxCash, BigDecimal socialFund, BigDecimal loansOut, BigDecimal serviceCharges, int totalShares,
                         BigDecimal shareValue, BigDecimal toShareOut, List<MemberPosition> members) {
    }

    @Transactional
    public VslaCycle start(UUID groupId, CycleRequest r, AuthContext ctx) {
        CustomerGroup g = groups.find(groupId, ctx);
        if (g.getType() != GroupType.VSLA) throw new AfriException("Only a VSLA runs share cycles", ResponseEnum.VALIDATION_ERROR);
        if (g.getStatus() != GroupStatus.ACTIVE) throw new AfriException("The group is " + g.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (cycleRepository.findFirstByGroupIdAndStatus(g.getId(), VslaCycle.Status.ACTIVE).isPresent()) throw new AfriException("A cycle is running", ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.sharePrice() == null || r.sharePrice().signum() <= 0 || r.serviceChargePercent() == null || r.serviceChargePercent().signum() < 0
                || r.startDate() == null || r.endDate() == null) {
            throw new AfriException("Give the share price, service charge and dates", ResponseEnum.VALIDATION_ERROR);
        }
        long months = java.time.temporal.ChronoUnit.MONTHS.between(r.startDate(), r.endDate());
        if (months < 6 || months > 18) throw new AfriException("A cycle runs 6 to 18 months (usually 9 to 12)", ResponseEnum.VALIDATION_ERROR);
        int min = r.minShares() == null ? 1 : r.minShares(), max = r.maxShares() == null ? 5 : r.maxShares();
        if (min < 0 || max < Math.max(1, min)) throw new AfriException("Give the share limits per meeting", ResponseEnum.VALIDATION_ERROR);
        VslaCycle c = new VslaCycle();
        c.setTenantId(g.getTenantId());
        c.setGroupId(g.getId());
        c.setCycleNo(cycleRepository.findByGroupIdOrderByCycleNoDesc(g.getId()).stream().findFirst().map(x -> x.getCycleNo() + 1).orElse(1));
        c.setSharePrice(r.sharePrice());
        c.setMinShares(min);
        c.setMaxShares(max);
        c.setSocialFundPerMeeting(r.socialFundPerMeeting() == null ? BigDecimal.ZERO : r.socialFundPerMeeting());
        c.setServiceChargePercent(r.serviceChargePercent());
        c.setLoanMultiple(r.loanMultiple() == null ? 3 : r.loanMultiple());
        c.setStartDate(r.startDate());
        c.setEndDate(r.endDate());
        c.setCreatedBy(ctx.userId());
        c = cycleRepository.save(c);
        // the social fund carries over from the last cycle
        Optional<VslaCycle> last = cycleRepository.findByGroupIdOrderByCycleNoDesc(g.getId()).stream().filter(x -> x.getStatus() == VslaCycle.Status.SHARED_OUT).findFirst();
        if (last.isPresent()) {
            BigDecimal social = socialBalance(entryRepository.findByCycleIdOrderByCreatedAt(last.get().getId()));
            if (social.signum() > 0) carry(c, social, "Social fund carried from cycle " + last.get().getCycleNo(), ctx);
        }
        g.setCycleNo(c.getCycleNo());
        groupRepository.save(g);
        return c;
    }

    @Transactional(readOnly = true)
    public Ledger ledger(UUID groupId, AuthContext ctx) {
        CustomerGroup g = groups.find(groupId, ctx);
        VslaCycle c = cycleRepository.findByGroupIdOrderByCycleNoDesc(g.getId()).stream().findFirst()
                .orElseThrow(() -> new AfriException("The group has no VSLA cycle", ResponseEnum.VALIDATION_ERROR));
        return ledger(g, c);
    }

    Ledger ledger(CustomerGroup g, VslaCycle c) {
        List<VslaEntry> entries = entryRepository.findByCycleIdOrderByCreatedAt(c.getId());
        BigDecimal box = boxCash(entries), social = socialBalance(entries);
        int totalShares = entries.stream().mapToInt(VslaEntry::getShares).sum();
        BigDecimal loans = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId()).stream()
                .map(m -> loanBalance(entries, m.getCustomerId())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal charges = entries.stream().filter(e -> e.getKind() == VslaEntry.Kind.SERVICE_CHARGE).map(VslaEntry::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal toShare = box.subtract(social);
        BigDecimal value = totalShares == 0 ? BigDecimal.ZERO : toShare.divide(BigDecimal.valueOf(totalShares), 6, RoundingMode.DOWN);
        if (c.getStatus() == VslaCycle.Status.SHARED_OUT) value = c.getShareValue();
        List<MemberPosition> members = new ArrayList<>();
        for (GroupMember m : memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId())) {
            List<VslaEntry> mine = entries.stream().filter(e -> e.getCustomerId().equals(m.getCustomerId())).toList();
            int shares = mine.stream().mapToInt(VslaEntry::getShares).sum();
            members.add(new MemberPosition(m.getCustomerId(), m.getDisplayName(), shares, sum(mine, VslaEntry.Kind.SHARES), loanBalance(entries, m.getCustomerId()),
                    sum(mine, VslaEntry.Kind.SOCIAL_FUND), sum(mine, VslaEntry.Kind.FINE),
                    c.getStatus() == VslaCycle.Status.SHARED_OUT ? sum(mine, VslaEntry.Kind.SHARE_OUT).negate() : payout(shares, value)));
        }
        return new Ledger(c, box, social, loans, charges, totalShares, value, toShare, members);
    }

    /** The share-out (BP-71): needs every internal loan repaid; by someone other than who started the cycle. */
    @Transactional
    public Ledger shareOut(UUID groupId, AuthContext ctx) {
        CustomerGroup g = groups.find(groupId, ctx);
        VslaCycle c = cycleRepository.findFirstByGroupIdAndStatus(g.getId(), VslaCycle.Status.ACTIVE)
                .orElseThrow(() -> new AfriException("No cycle is running", ResponseEnum.VALIDATION_ERROR));
        AccessChangeRequest.requireDifferent(c.getCreatedBy(), ctx.userId());
        Ledger l = ledger(g, c);
        List<String> owing = l.members().stream().filter(m -> m.loanBalance().signum() > 0)
                .map(m -> m.name() + " " + m.loanBalance().toPlainString()).toList();
        if (!owing.isEmpty()) throw new AfriException("Internal loans are still owed: " + String.join(", ", owing), ResponseEnum.VALIDATION_ERROR);
        if (l.totalShares() == 0) throw new AfriException("No shares were bought this cycle", ResponseEnum.VALIDATION_ERROR);
        BigDecimal paid = BigDecimal.ZERO;
        for (MemberPosition m : l.members()) {
            if (m.payout().signum() == 0) continue;
            VslaEntry e = new VslaEntry();
            e.setTenantId(c.getTenantId());
            e.setCycleId(c.getId());
            e.setCustomerId(m.customerId());
            e.setKind(VslaEntry.Kind.SHARE_OUT);
            e.setShares(0);
            e.setAmount(m.payout().negate());
            e.setNarration(m.shares() + " shares at " + l.shareValue().setScale(2, RoundingMode.DOWN).toPlainString());
            e.setCreatedBy(ctx.userId());
            entryRepository.save(e);
            paid = paid.add(m.payout());
        }
        c.setShareValue(l.shareValue());
        c.setStatus(VslaCycle.Status.SHARED_OUT);
        c.setSharedOutAt(LocalDateTime.now());
        c.setSharedOutBy(ctx.userId());
        cycleRepository.save(c);
        log.info("VSLA_SHARE_OUT {} cycle {}: {} shares at {}, {} paid out, {} left in the box (social fund and rounding)", g.getGroupNo(), c.getCycleNo(),
                l.totalShares(), l.shareValue(), paid, l.boxCash().subtract(paid));
        return ledger(g, c);
    }

    private void carry(VslaCycle c, BigDecimal amount, String narration, AuthContext ctx) {
        GroupMember first = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(c.getGroupId()).stream()
                .filter(m -> m.getRole() == MemberRole.TREASURER).findFirst()
                .orElseGet(() -> memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(c.getGroupId()).get(0));
        VslaEntry e = new VslaEntry();
        e.setTenantId(c.getTenantId());
        e.setCycleId(c.getId());
        e.setCustomerId(first.getCustomerId()); // held for the group by its treasurer
        e.setKind(VslaEntry.Kind.SOCIAL_FUND);
        e.setShares(0);
        e.setAmount(amount);
        e.setNarration(narration);
        e.setCreatedBy(ctx.userId());
        entryRepository.save(e);
    }

    // ---------------------------------------------------------------- ledger arithmetic

    /** Cash in the group's box: everything paid in less everything paid out (service charges are owed, not cash). */
    static BigDecimal boxCash(List<VslaEntry> entries) {
        return entries.stream().filter(e -> !NOT_CASH.contains(e.getKind())).map(VslaEntry::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static BigDecimal socialBalance(List<VslaEntry> entries) {
        return entries.stream().filter(e -> e.getKind() == VslaEntry.Kind.SOCIAL_FUND || e.getKind() == VslaEntry.Kind.SOCIAL_PAYOUT)
                .map(VslaEntry::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What a member owes the box: loans taken plus service charges, less repayments. */
    static BigDecimal loanBalance(List<VslaEntry> entries, UUID customerId) {
        BigDecimal b = BigDecimal.ZERO;
        for (VslaEntry e : entries) {
            if (!e.getCustomerId().equals(customerId)) continue;
            switch (e.getKind()) {
                case LOAN_OUT -> b = b.add(e.getAmount().negate());
                case SERVICE_CHARGE -> b = b.add(e.getAmount());
                case LOAN_REPAID -> b = b.subtract(e.getAmount());
                default -> { }
            }
        }
        return b;
    }

    private static BigDecimal sum(List<VslaEntry> entries, VslaEntry.Kind kind) {
        return entries.stream().filter(e -> e.getKind() == kind).map(VslaEntry::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal payout(int shares, BigDecimal value) {
        return value.multiply(BigDecimal.valueOf(shares)).setScale(0, RoundingMode.DOWN); // whole shillings; the rest stays in the box
    }
}
