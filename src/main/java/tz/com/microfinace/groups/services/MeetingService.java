package tz.com.microfinace.groups.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.SecureTokens;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.groups.entities.*;
import tz.com.microfinace.groups.repositories.*;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static tz.com.microfinace.groups.services.GroupService.nz;
import static tz.com.microfinace.groups.services.GroupService.tenant;

/**
 * The group meeting (BP-32, FR-GRP-03/04/05). The collection sheet lists each member's dues; the officer records
 * attendance and what each member paid; at submission fines are applied and a shortfall is covered by co-members
 * (as recorded) and then the group fund, the rest staying as arrears; the chairperson confirms the minutes by a code
 * sent to their phone (or signed minutes); a second person receives the handover once, through the meeting clearing
 * account 2480, and posts each member's repayment and savings from it. A VSLA keeps its cash: its meeting only
 * writes the members' ledger. Training sessions (BP-10 step 4) record attendance only.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MeetingService {
    static final String GROUP_FUNDS = "2470";
    private static final int CODE_MINUTES = 30;

    private final GroupService groups;
    private final GroupMemberRepository memberRepository;
    private final GroupMeetingRepository meetingRepository;
    private final GroupFundEntryRepository fundRepository;
    private final VslaCycleRepository cycleRepository;
    private final VslaEntryRepository vslaRepository;
    private final LoanPortfolio loanPortfolio;
    private final LoanService loanService;
    private final LoanBook loanBook;
    private final SavingsService savingsService;
    private final SavingsDirectory savingsDirectory;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final TellerCash tellerCash;
    private final CustomerService customerService;
    private final OfferSms sms;
    private final FileService fileService;

    public record MemberDue(UUID customerId, String name, MemberRole role, List<String> loans, BigDecimal repaymentDue, BigDecimal overdue,
                            BigDecimal savingsDue, BigDecimal groupFundDue, BigDecimal socialFundDue, int sharesHeld, BigDecimal vslaLoanBalance) {
    }

    public record Sheet(UUID groupId, String groupName, GroupType type, LocalDate date, List<MemberDue> members, BigDecimal repaymentDue,
                        BigDecimal savingsDue, BigDecimal groupFund, BigDecimal socialFund, VslaInfo vsla) {
    }

    public record VslaInfo(UUID cycleId, int cycleNo, BigDecimal sharePrice, int minShares, int maxShares, BigDecimal boxCash) {
    }

    public record LineInput(UUID customerId, Boolean present, Boolean late, BigDecimal repaid, BigDecimal coMemberCover, BigDecimal saved,
                            BigDecimal groupFund, BigDecimal socialFund, BigDecimal socialPayout, BigDecimal fine, Integer sharesBought,
                            BigDecimal vslaLoanTaken, BigDecimal vslaLoanRepaid) {
    }

    public record RecordRequest(List<LineInput> lines, String minutes, UUID minutesFileId, BigDecimal latitude, BigDecimal longitude) {
    }

    // ---------------------------------------------------------------- collection sheet (FR-GRP-03)

    @Transactional(readOnly = true)
    public Sheet sheet(UUID groupId, LocalDate date, AuthContext ctx) {
        CustomerGroup g = groups.find(groupId, ctx);
        return sheet(g, date == null ? LocalDate.now() : date);
    }

    Sheet sheet(CustomerGroup g, LocalDate date) {
        GroupSettings s = groups.settings(g.getTenantId());
        List<GroupMember> members = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId());
        List<LoanPortfolio.GroupMemberLoan> loans = g.getType() == GroupType.VSLA ? List.of()
                : loanPortfolio.groupLoans(g.getTenantId(), g.getId(), date).stream().filter(l -> "ACTIVE".equals(l.status())).toList();
        VslaCycle cycle = g.getType() == GroupType.VSLA ? cycleRepository.findFirstByGroupIdAndStatus(g.getId(), VslaCycle.Status.ACTIVE).orElse(null) : null;
        List<VslaEntry> ledger = cycle == null ? List.of() : vslaRepository.findByCycleIdOrderByCreatedAt(cycle.getId());
        List<MemberDue> out = new ArrayList<>();
        for (GroupMember m : members) {
            List<LoanPortfolio.GroupMemberLoan> mine = loans.stream().filter(l -> l.customerId().equals(m.getCustomerId())).toList();
            BigDecimal due = mine.stream().map(LoanPortfolio.GroupMemberLoan::dueBy).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal overdue = mine.stream().map(LoanPortfolio.GroupMemberLoan::overdue).reduce(BigDecimal.ZERO, BigDecimal::add);
            int shares = ledger.stream().filter(e -> e.getCustomerId().equals(m.getCustomerId())).mapToInt(VslaEntry::getShares).sum();
            out.add(new MemberDue(m.getCustomerId(), m.getDisplayName(), m.getRole(), mine.stream().map(LoanPortfolio.GroupMemberLoan::loanNo).toList(), due, overdue,
                    g.getType() == GroupType.VSLA ? BigDecimal.ZERO : s.getSavingsPerMeeting(), g.getType() == GroupType.VSLA ? BigDecimal.ZERO : s.getGroupFundPerMeeting(),
                    cycle != null ? cycle.getSocialFundPerMeeting() : s.getSocialFundPerMeeting(), shares, VslaService.loanBalance(ledger, m.getCustomerId())));
        }
        return new Sheet(g.getId(), g.getName(), g.getType(), date, out, sum(out, MemberDue::repaymentDue), sum(out, MemberDue::savingsDue),
                g.getType() == GroupType.VSLA ? BigDecimal.ZERO : fundRepository.balance(g.getId(), GroupFundEntry.Fund.GROUP_SAVINGS),
                g.getType() == GroupType.VSLA ? VslaService.socialBalance(ledger) : fundRepository.balance(g.getId(), GroupFundEntry.Fund.SOCIAL),
                cycle == null ? null : new VslaInfo(cycle.getId(), cycle.getCycleNo(), cycle.getSharePrice(), cycle.getMinShares(), cycle.getMaxShares(), VslaService.boxCash(ledger)));
    }

    // ---------------------------------------------------------------- the meeting

    @Transactional
    public GroupMeeting open(UUID groupId, LocalDate date, GroupMeeting.Kind kind, AuthContext ctx) {
        CustomerGroup g = groups.find(groupId, ctx);
        GroupMeeting.Kind k = kind == null ? GroupMeeting.Kind.REGULAR : kind;
        LocalDate d = date == null ? LocalDate.now() : date;
        if (d.isAfter(LocalDate.now())) throw new AfriException("A meeting is recorded on or after the day it is held", ResponseEnum.VALIDATION_ERROR);
        if (k == GroupMeeting.Kind.REGULAR && g.getStatus() != GroupStatus.ACTIVE) {
            throw new AfriException("The group is " + g.getStatus() + "; it holds regular meetings once recognised (training sessions before)", ResponseEnum.VALIDATION_ERROR);
        }
        if (k == GroupMeeting.Kind.TRAINING && g.getStatus() == GroupStatus.CLOSED) throw new AfriException("The group is closed", ResponseEnum.VALIDATION_ERROR);
        if (g.getType() == GroupType.VSLA && k == GroupMeeting.Kind.REGULAR && cycleRepository.findFirstByGroupIdAndStatus(g.getId(), VslaCycle.Status.ACTIVE).isEmpty()) {
            throw new AfriException("Start the VSLA cycle first (share price, limits, service charge)", ResponseEnum.VALIDATION_ERROR);
        }
        if (meetingRepository.existsByGroupIdAndMeetingDateAndKind(g.getId(), d, k)) throw new AfriException("The group already has a " + k + " meeting on " + d, ResponseEnum.VALIDATION_ERROR);
        GroupMeeting m = new GroupMeeting();
        m.setTenantId(g.getTenantId());
        m.setGroupId(g.getId());
        m.setMeetingNo(DocumentNumbers.next("MT", no -> meetingRepository.existsByTenantIdAndMeetingNo(g.getTenantId(), no)));
        m.setMeetingDate(d);
        m.setKind(k);
        m.setCreatedBy(ctx.userId());
        for (MemberDue due : sheet(g, d).members()) {
            MeetingLine l = new MeetingLine();
            l.setCustomerId(due.customerId());
            l.setDisplayName(due.name());
            l.setRepaymentDue(k == GroupMeeting.Kind.TRAINING ? BigDecimal.ZERO : due.repaymentDue());
            l.setSavingsDue(k == GroupMeeting.Kind.TRAINING ? BigDecimal.ZERO : due.savingsDue());
            m.getLines().add(l);
        }
        m.setMemberCount(m.getLines().size());
        return meetingRepository.save(m);
    }

    /** Attendance and what each member paid (FR-GRP-04), recorded by the officer; can be recorded again until submitted. */
    @Transactional
    public GroupMeeting record(UUID meetingId, RecordRequest r, AuthContext ctx) {
        GroupMeeting m = meeting(meetingId, GroupMeeting.Status.OPEN, ctx);
        CustomerGroup g = groups.find(m.getGroupId(), ctx);
        if (r == null || r.lines() == null) throw new AfriException("Give the members' lines", ResponseEnum.VALIDATION_ERROR);
        VslaCycle cycle = g.getType() == GroupType.VSLA ? cycleRepository.findFirstByGroupIdAndStatus(g.getId(), VslaCycle.Status.ACTIVE).orElse(null) : null;
        List<VslaEntry> ledger = cycle == null ? List.of() : vslaRepository.findByCycleIdOrderByCreatedAt(cycle.getId());
        for (LineInput in : r.lines()) {
            MeetingLine l = m.getLines().stream().filter(x -> x.getCustomerId().equals(in.customerId())).findFirst()
                    .orElseThrow(() -> new AfriException("Not on this meeting's sheet: " + in.customerId(), ResponseEnum.VALIDATION_ERROR));
            l.setPresent(Boolean.TRUE.equals(in.present()));
            l.setLate(Boolean.TRUE.equals(in.late()));
            if (m.getKind() == GroupMeeting.Kind.TRAINING) continue;
            l.setRepaid(amount(in.repaid(), "repaid"));
            l.setCoMemberCover(amount(in.coMemberCover(), "coMemberCover"));
            l.setSaved(amount(in.saved(), "saved"));
            l.setGroupFund(amount(in.groupFund(), "groupFund"));
            l.setSocialFund(amount(in.socialFund(), "socialFund"));
            l.setSocialPayout(amount(in.socialPayout(), "socialPayout"));
            l.setFine(in.fine() == null ? null : amount(in.fine(), "fine"));
            l.setSharesBought(in.sharesBought() == null ? 0 : in.sharesBought());
            l.setVslaLoanTaken(amount(in.vslaLoanTaken(), "vslaLoanTaken"));
            l.setVslaLoanRepaid(amount(in.vslaLoanRepaid(), "vslaLoanRepaid"));
            if (g.getType() == GroupType.VSLA) {
                if (l.getRepaid().signum() > 0 || l.getCoMemberCover().signum() > 0 || l.getSaved().signum() > 0 || l.getGroupFund().signum() > 0) {
                    throw new AfriException("A VSLA meeting records shares, social fund, fines and internal loans", ResponseEnum.VALIDATION_ERROR);
                }
                if (l.getSharesBought() != 0 && (l.getSharesBought() < cycle.getMinShares() || l.getSharesBought() > cycle.getMaxShares())) {
                    throw new AfriException(l.getDisplayName() + ": a member buys " + cycle.getMinShares() + " to " + cycle.getMaxShares() + " shares a meeting", ResponseEnum.VALIDATION_ERROR);
                }
                BigDecimal owed = VslaService.loanBalance(ledger, l.getCustomerId());
                BigDecimal balance = owed.add(charge(cycle, g, owed)); // with this meeting's service charge
                if (l.getVslaLoanRepaid().compareTo(balance) > 0) {
                    throw new AfriException(l.getDisplayName() + " owes the group " + balance.toPlainString(), ResponseEnum.VALIDATION_ERROR);
                }
                if (l.getVslaLoanTaken().signum() > 0) {
                    int shares = ledger.stream().filter(e -> e.getCustomerId().equals(l.getCustomerId())).mapToInt(VslaEntry::getShares).sum() + l.getSharesBought();
                    BigDecimal limit = cycle.getSharePrice().multiply(BigDecimal.valueOf((long) shares * cycle.getLoanMultiple())).subtract(balance);
                    if (l.getVslaLoanTaken().compareTo(limit) > 0) {
                        throw new AfriException(l.getDisplayName() + " may borrow up to " + limit.max(BigDecimal.ZERO).toPlainString() + " (" + cycle.getLoanMultiple()
                                + " times their shares, less what they owe)", ResponseEnum.VALIDATION_ERROR);
                    }
                }
            } else if (l.getSharesBought() != 0 || l.getVslaLoanTaken().signum() > 0 || l.getVslaLoanRepaid().signum() > 0) {
                throw new AfriException("Shares and internal loans are for VSLA groups", ResponseEnum.VALIDATION_ERROR);
            }
        }
        if (g.getType() == GroupType.VSLA && m.getKind() == GroupMeeting.Kind.REGULAR) { // the box must hold what is lent out at the meeting
            BigDecimal in = m.getLines().stream().map(l -> cycle.getSharePrice().multiply(BigDecimal.valueOf(l.getSharesBought())).add(l.getSocialFund())
                    .add(nz(l.getFine())).add(l.getVslaLoanRepaid())).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal out = m.getLines().stream().map(l -> l.getVslaLoanTaken().add(l.getSocialPayout())).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal box = VslaService.boxCash(ledger).add(in).subtract(out);
            BigDecimal social = VslaService.socialBalance(ledger).add(m.getLines().stream().map(MeetingLine::getSocialFund).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .subtract(m.getLines().stream().map(MeetingLine::getSocialPayout).reduce(BigDecimal.ZERO, BigDecimal::add));
            if (box.signum() < 0) throw new AfriException("The box would be short by " + box.negate().toPlainString(), ResponseEnum.VALIDATION_ERROR);
            if (social.signum() < 0) throw new AfriException("The social fund holds less than the payouts", ResponseEnum.VALIDATION_ERROR);
        }
        m.setMinutes(r.minutes() == null ? m.getMinutes() : r.minutes().trim());
        if (r.minutesFileId() != null) m.setMinutesFileId(r.minutesFileId());
        if (r.latitude() != null) m.setLatitude(r.latitude());
        if (r.longitude() != null) m.setLongitude(r.longitude());
        m.setUpdatedBy(ctx.userId());
        return meetingRepository.save(m);
    }

    /** Fines, the repayment waterfall (FR-GRP-05) and the handover total; a training session is complete here. */
    @Transactional
    public GroupMeeting submit(UUID meetingId, AuthContext ctx) {
        GroupMeeting m = meeting(meetingId, GroupMeeting.Status.OPEN, ctx);
        CustomerGroup g = groups.find(m.getGroupId(), ctx);
        GroupSettings s = groups.settings(g.getTenantId());
        m.setPresentCount((int) m.getLines().stream().filter(MeetingLine::isPresent).count());
        m.setSubmittedAt(LocalDateTime.now());
        if (m.getKind() == GroupMeeting.Kind.TRAINING) {
            m.setStatus(GroupMeeting.Status.POSTED);
            return meetingRepository.save(m);
        }
        if (m.getMinutes() == null || m.getMinutes().isBlank()) throw new AfriException("Record the minutes", ResponseEnum.VALIDATION_ERROR);
        // the group fund covers shortfalls only from what it held before the meeting plus what came in at it
        BigDecimal fund = fundRepository.balance(g.getId(), GroupFundEntry.Fund.GROUP_SAVINGS)
                .add(m.getLines().stream().map(l -> l.getGroupFund().add(nz(l.getFine()))).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal handover = BigDecimal.ZERO;
        for (MeetingLine l : m.getLines()) {
            if (l.getFine() == null) l.setFine(!l.isPresent() ? s.getAbsenceFine() : l.isLate() ? s.getLateFine() : BigDecimal.ZERO);
            if (g.getType() == GroupType.VSLA) continue;
            BigDecimal paid = l.getRepaid().add(l.getCoMemberCover());
            BigDecimal shortfall = l.getRepaymentDue().subtract(paid).max(BigDecimal.ZERO);
            BigDecimal cover = s.isCoverFromGroupFund() ? shortfall.min(fund).max(BigDecimal.ZERO) : BigDecimal.ZERO;
            fund = fund.subtract(cover);
            l.setGroupFundCover(cover);
            l.setUncovered(shortfall.subtract(cover));
            handover = handover.add(paid).add(l.getSaved()).add(l.getGroupFund()).add(l.getSocialFund()).add(l.getFine()).subtract(l.getSocialPayout());
        }
        if (g.getType() != GroupType.VSLA) {
            BigDecimal social = fundRepository.balance(g.getId(), GroupFundEntry.Fund.SOCIAL)
                    .add(m.getLines().stream().map(l -> l.getSocialFund().subtract(l.getSocialPayout())).reduce(BigDecimal.ZERO, BigDecimal::add));
            if (social.signum() < 0) throw new AfriException("The social fund holds less than the payouts", ResponseEnum.VALIDATION_ERROR);
            if (handover.signum() < 0) throw new AfriException("More is paid out than collected", ResponseEnum.VALIDATION_ERROR);
        }
        m.setHandoverTotal(handover);
        m.setStatus(GroupMeeting.Status.SUBMITTED);
        m.setUpdatedBy(ctx.userId());
        log.info("Meeting {} of {} submitted: {} of {} present, handover {}", m.getMeetingNo(), g.getGroupNo(), m.getPresentCount(), m.getMemberCount(), handover);
        return meetingRepository.save(m);
    }

    /** The chairperson approves the minutes and figures with a code sent to their phone (BP-32 meeting step 6). */
    @Transactional
    public GroupMeeting sendConfirmCode(UUID meetingId, AuthContext ctx) {
        GroupMeeting m = meeting(meetingId, GroupMeeting.Status.SUBMITTED, ctx);
        CustomerGroup g = groups.find(m.getGroupId(), ctx);
        GroupMember chair = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId()).stream().filter(x -> x.getRole() == MemberRole.CHAIR).findFirst()
                .orElseThrow(() -> new AfriException("The group has no chairperson", ResponseEnum.VALIDATION_ERROR));
        CustomerContactView c = customerService.getContact(g.getTenantId(), chair.getCustomerId());
        if (c.phone() == null || c.phone().isBlank() || !sms.configured()) {
            throw new AfriException("No phone or SMS: have the chairperson sign the minutes and upload them", ResponseEnum.VALIDATION_ERROR);
        }
        String code = SecureTokens.newCode();
        BigDecimal repaid = m.getLines().stream().map(l -> l.getRepaid().add(l.getCoMemberCover())).reduce(BigDecimal.ZERO, BigDecimal::add);
        sms.send(c.phone(), "sw".equals(c.preferredLanguage())
                ? "Namba " + code + " ni kuthibitisha kikao " + m.getMeetingNo() + " cha " + g.getName() + ": waliohudhuria " + m.getPresentCount() + "/" + m.getMemberCount()
                + ", marejesho " + g.getCurrency() + " " + money(repaid) + ", jumla ya kukabidhi " + g.getCurrency() + " " + money(m.getHandoverTotal()) + "."
                : "Code " + code + " confirms meeting " + m.getMeetingNo() + " of " + g.getName() + ": " + m.getPresentCount() + "/" + m.getMemberCount()
                + " present, repayments " + g.getCurrency() + " " + money(repaid) + ", handover " + g.getCurrency() + " " + money(m.getHandoverTotal()) + ".");
        m.setConfirmCodeHash(SecureTokens.hash(code));
        m.setConfirmCodeSentAt(LocalDateTime.now());
        return meetingRepository.save(m);
    }

    @Transactional
    public GroupMeeting confirm(UUID meetingId, String code, UUID signedMinutesFileId, AuthContext ctx) {
        GroupMeeting m = meeting(meetingId, GroupMeeting.Status.SUBMITTED, ctx);
        if (signedMinutesFileId != null) {
            Object file;
            try {
                file = fileService.getFileById(signedMinutesFileId.toString(), ctx);
            } catch (RuntimeException e) {
                file = null;
            }
            if (file == null) throw new AfriException("The signed minutes are not among the uploaded files", ResponseEnum.VALIDATION_ERROR);
            m.setMinutesFileId(signedMinutesFileId);
            m.setConfirmedWith("SIGNED_MINUTES");
        } else {
            if (m.getConfirmCodeHash() == null) throw new AfriException("Send the chairperson the code first", ResponseEnum.VALIDATION_ERROR);
            if (m.getConfirmCodeSentAt().plusMinutes(CODE_MINUTES).isBefore(LocalDateTime.now())) throw new AfriException("The code has expired; send a new one", ResponseEnum.VALIDATION_ERROR);
            if (!m.getConfirmCodeHash().equals(SecureTokens.hash(code == null ? "" : code.trim()))) throw new AfriException("The code is not right", ResponseEnum.VALIDATION_ERROR);
            m.setConfirmCodeHash(null);
            m.setConfirmedWith("CHAIR_OTP");
        }
        m.setConfirmedAt(LocalDateTime.now());
        m.setStatus(GroupMeeting.Status.CONFIRMED);
        return meetingRepository.save(m);
    }

    /**
     * Receives the handover and posts the meeting (BP-32 meeting step 7): Dr cash, bank or mobile money; Cr meeting
     * clearing 2480 for the total; then from 2480 each member's loan repayment and savings deposit, and the group and
     * social funds (2470). A shortfall covered by the group fund is Dr 2470, Cr 2480 into the repayment. 2480 ends at
     * zero for the meeting. By someone other than the officer who recorded it.
     */
    @Transactional
    public GroupMeeting post(UUID meetingId, Channel channel, String reference, AuthContext ctx) {
        GroupMeeting m = meeting(meetingId, GroupMeeting.Status.CONFIRMED, ctx);
        CustomerGroup g = groups.find(m.getGroupId(), ctx);
        AccessChangeRequest.requireDifferent(m.getCreatedBy(), ctx.userId());
        if (g.getType() == GroupType.VSLA) return postVsla(m, g, ctx);
        if (channel == null || channel == Channel.SAVINGS_OFFSET || channel == Channel.REFINANCE || channel == Channel.GROUP_MEETING) {
            throw new AfriException("The handover comes in as CASH, BANK or MOBILE_MONEY", ResponseEnum.VALIDATION_ERROR);
        }
        if (channel != Channel.CASH && (reference == null || reference.isBlank())) throw new AfriException("Give the " + channel + " reference", ResponseEnum.VALIDATION_ERROR);
        UUID tenantId = g.getTenantId();
        glAccounts.ensureDefaultAccount(tenantId, GROUP_FUNDS, ctx.userId());
        glAccounts.ensureDefaultAccount(tenantId, LoanBook.GROUP_MEETING_CLEARING, ctx.userId());
        String clearing = LoanBook.GROUP_MEETING_CLEARING;
        // 1. the handover, once
        if (m.getHandoverTotal().signum() > 0) {
            LoanBook.ChannelLeg leg = loanBook.channel(tenantId, g.getBranchId(), channel, ctx.userId(), true, m.getHandoverTotal(), g.getCurrency());
            m.setJournalEntryId(postingService.post(new PostingService.Posting(tenantId, "GROUP_MEETING:" + m.getId(), "GROUP_MEETING_HANDOVER", LocalDate.now(),
                    "Group meeting " + m.getMeetingNo() + " of " + g.getName() + " handed over", g.getCurrency(), List.of(
                    PostingService.Line.debit(leg.accountCode(), leg.branchId(), m.getHandoverTotal()),
                    PostingService.Line.credit(clearing, g.getBranchId(), m.getHandoverTotal())), ctx.userId())).getId());
            if (leg.till() != null) tellerCash.record(tenantId, leg.till(), true, m.getHandoverTotal(), "GROUP_MEETING:" + m.getId(), "Group meeting " + m.getMeetingNo(), ctx.userId());
        }
        // 2. the funds: what came in to the group and social funds, payouts and the waterfall cover out of them
        BigDecimal coverNeeded = m.getLines().stream().map(MeetingLine::getGroupFundCover).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal fundNow = fundRepository.balance(g.getId(), GroupFundEntry.Fund.GROUP_SAVINGS)
                .add(m.getLines().stream().map(l -> l.getGroupFund().add(nz(l.getFine()))).reduce(BigDecimal.ZERO, BigDecimal::add));
        if (coverNeeded.compareTo(fundNow) > 0) {
            throw new AfriException("The group fund now holds " + fundNow.toPlainString() + ", less than the " + coverNeeded.toPlainString()
                    + " this meeting covers from it; record the meeting again", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal fundIn = BigDecimal.ZERO, fundOut = BigDecimal.ZERO;
        for (MeetingLine l : m.getLines()) {
            fundIn = fundIn.add(fund(m, g, l, GroupFundEntry.Fund.GROUP_SAVINGS, l.getGroupFund().add(nz(l.getFine())), "Group fund and fines", ctx));
            fundIn = fundIn.add(fund(m, g, l, GroupFundEntry.Fund.SOCIAL, l.getSocialFund(), "Social fund", ctx));
            fundOut = fundOut.add(fund(m, g, l, GroupFundEntry.Fund.SOCIAL, l.getSocialPayout().negate(), "Social fund payout", ctx).negate());
            fundOut = fundOut.add(fund(m, g, l, GroupFundEntry.Fund.GROUP_SAVINGS, l.getGroupFundCover().negate(), "Group fund covers the repayment of " + l.getDisplayName(), ctx).negate());
        }
        List<PostingService.Line> fundLines = new ArrayList<>();
        if (fundIn.signum() > 0) {
            fundLines.add(PostingService.Line.debit(clearing, g.getBranchId(), fundIn));
            fundLines.add(PostingService.Line.credit(GROUP_FUNDS, g.getBranchId(), fundIn));
        }
        if (fundOut.signum() > 0) {
            fundLines.add(PostingService.Line.debit(GROUP_FUNDS, g.getBranchId(), fundOut));
            fundLines.add(PostingService.Line.credit(clearing, g.getBranchId(), fundOut));
        }
        if (!fundLines.isEmpty()) {
            postingService.post(new PostingService.Posting(tenantId, "GROUP_FUNDS:" + m.getId(), "GROUP_FUNDS", LocalDate.now(),
                    "Group and social funds at meeting " + m.getMeetingNo(), g.getCurrency(), fundLines, ctx.userId()));
        }
        // 3. each member's repayment and savings, from the clearing account
        List<LoanPortfolio.GroupMemberLoan> loans = loanPortfolio.groupLoans(tenantId, g.getId(), m.getMeetingDate()).stream()
                .filter(l -> "ACTIVE".equals(l.status())).sorted(Comparator.comparing(LoanPortfolio.GroupMemberLoan::disbursedOn)).toList();
        for (MeetingLine l : m.getLines()) {
            BigDecimal toLoans = l.getRepaid().add(l.getCoMemberCover()).add(l.getGroupFundCover());
            for (LoanPortfolio.GroupMemberLoan loan : loans.stream().filter(x -> x.customerId().equals(l.getCustomerId())).toList()) {
                if (toLoans.signum() <= 0) break;
                BigDecimal pay = toLoans.min(loan.outstanding());
                if (pay.signum() <= 0) continue;
                loanService.repay(loan.loanId(), new RepaymentRequest(pay, Channel.GROUP_MEETING, m.getMeetingNo() + "-" + loan.loanNo(),
                        "Group meeting " + m.getMeetingNo()), "GROUP_MEETING:" + m.getId() + ":" + loan.loanId(), ctx);
                toLoans = toLoans.subtract(pay);
            }
            if (toLoans.signum() > 0) {
                throw new AfriException(l.getDisplayName() + " paid " + toLoans.toPlainString() + " more than their group loans owe; record it as savings", ResponseEnum.VALIDATION_ERROR);
            }
            if (l.getSaved().signum() > 0) {
                UUID account = savingsAccount(g, l.getCustomerId(), ctx);
                TransactionRequest t = new TransactionRequest();
                t.setAmount(l.getSaved());
                t.setChannel(tz.com.microfinace.savings.entities.Channel.GROUP_MEETING);
                t.setExternalRef(m.getMeetingNo() + "-" + l.getCustomerId().toString().substring(0, 8));
                t.setNarration("Group meeting " + m.getMeetingNo());
                savingsService.deposit(account, t, "GROUP_MEETING:" + m.getId() + ":" + l.getCustomerId() + ":SAVINGS", ctx);
            }
        }
        m.setHandoverChannel(channel.name());
        m.setHandoverReference(reference == null || reference.isBlank() ? null : reference.trim());
        m.setPostedBy(ctx.userId());
        m.setPostedAt(LocalDateTime.now());
        m.setStatus(GroupMeeting.Status.POSTED);
        log.info("GROUP_MEETING_POSTED {} of {}: {} handed over by {}", m.getMeetingNo(), g.getGroupNo(), m.getHandoverTotal(), channel);
        return meetingRepository.save(m);
    }

    private GroupMeeting postVsla(GroupMeeting m, CustomerGroup g, AuthContext ctx) {
        VslaCycle cycle = cycleRepository.findFirstByGroupIdAndStatus(g.getId(), VslaCycle.Status.ACTIVE)
                .orElseThrow(() -> new AfriException("The VSLA has no active cycle", ResponseEnum.VALIDATION_ERROR));
        List<VslaEntry> ledger = vslaRepository.findByCycleIdOrderByCreatedAt(cycle.getId());
        for (MeetingLine l : m.getLines()) {
            // the service charge runs on what the member owed coming into the meeting (BP-71)
            BigDecimal owed = VslaService.loanBalance(ledger, l.getCustomerId());
            BigDecimal charge = charge(cycle, g, owed);
            entry(cycle, m, l, VslaEntry.Kind.SERVICE_CHARGE, 0, charge, "Service charge on " + owed.toPlainString());
            entry(cycle, m, l, VslaEntry.Kind.SHARES, l.getSharesBought(), cycle.getSharePrice().multiply(BigDecimal.valueOf(l.getSharesBought())), "Shares");
            entry(cycle, m, l, VslaEntry.Kind.SOCIAL_FUND, 0, l.getSocialFund(), "Social fund");
            entry(cycle, m, l, VslaEntry.Kind.SOCIAL_PAYOUT, 0, l.getSocialPayout().negate(), "Social fund payout");
            entry(cycle, m, l, VslaEntry.Kind.FINE, 0, nz(l.getFine()), "Fine");
            entry(cycle, m, l, VslaEntry.Kind.LOAN_REPAID, 0, l.getVslaLoanRepaid(), "Loan repaid");
            entry(cycle, m, l, VslaEntry.Kind.LOAN_OUT, 0, l.getVslaLoanTaken().negate(), "Loan from the box");
        }
        m.setPostedBy(ctx.userId());
        m.setPostedAt(LocalDateTime.now());
        m.setStatus(GroupMeeting.Status.POSTED);
        return meetingRepository.save(m);
    }

    /** The cycle's monthly service charge for one meeting period on what a member owes, in whole units. */
    static BigDecimal charge(VslaCycle cycle, CustomerGroup g, BigDecimal owed) {
        BigDecimal months = BigDecimal.valueOf(g.getMeetingFrequency().days()).divide(BigDecimal.valueOf(30), 6, RoundingMode.HALF_UP);
        return owed.multiply(cycle.getServiceChargePercent()).multiply(months).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
    }

    private void entry(VslaCycle cycle, GroupMeeting m, MeetingLine l, VslaEntry.Kind kind, int shares, BigDecimal amount, String narration) {
        if (shares == 0 && amount.signum() == 0) return;
        VslaEntry e = new VslaEntry();
        e.setTenantId(cycle.getTenantId());
        e.setCycleId(cycle.getId());
        e.setCustomerId(l.getCustomerId());
        e.setMeetingId(m.getId());
        e.setKind(kind);
        e.setShares(shares);
        e.setAmount(amount);
        e.setNarration(narration + " (" + m.getMeetingNo() + ")");
        vslaRepository.save(e);
    }

    private BigDecimal fund(GroupMeeting m, CustomerGroup g, MeetingLine l, GroupFundEntry.Fund fund, BigDecimal amount, String narration, AuthContext ctx) {
        if (amount.signum() == 0) return BigDecimal.ZERO;
        GroupFundEntry e = new GroupFundEntry();
        e.setTenantId(g.getTenantId());
        e.setGroupId(g.getId());
        e.setBranchId(g.getBranchId());
        e.setCurrency(g.getCurrency());
        e.setFund(fund);
        e.setAmount(amount);
        e.setCustomerId(l.getCustomerId());
        e.setMeetingId(m.getId());
        e.setNarration(narration + " (" + m.getMeetingNo() + ")");
        e.setCreatedBy(ctx.userId());
        fundRepository.save(e);
        return amount;
    }

    /** The member's account for meeting savings: of the configured product if set, else their first open account in the group's currency. */
    private UUID savingsAccount(CustomerGroup g, UUID customerId, AuthContext ctx) {
        UUID product = groups.settings(g.getTenantId()).getSavingsProductId();
        for (UUID id : savingsDirectory.openAccountsOf(g.getTenantId(), customerId)) {
            var a = savingsService.getAccount(id, ctx);
            if (g.getCurrency().equals(a.getCurrency()) && (product == null || product.equals(a.getProductId()))) return id;
        }
        throw new AfriException("The member " + customerId + " has no open savings account for meeting savings", ResponseEnum.VALIDATION_ERROR);
    }

    @Transactional(readOnly = true)
    public List<GroupMeeting> meetings(UUID groupId, AuthContext ctx) {
        return meetingRepository.findByGroupIdOrderByMeetingDateDesc(groups.find(groupId, ctx).getId());
    }

    @Transactional(readOnly = true)
    public GroupMeeting get(UUID meetingId, AuthContext ctx) {
        return meetingRepository.findByIdAndTenantId(meetingId, tenant(ctx)).orElseThrow(() -> new AfriException("Meeting not found", ResponseEnum.NOT_FOUND));
    }

    private GroupMeeting meeting(UUID id, GroupMeeting.Status status, AuthContext ctx) {
        GroupMeeting m = get(id, ctx);
        if (m.getStatus() != status) throw new AfriException("The meeting is " + m.getStatus() + ", not " + status, ResponseEnum.VALIDATION_ERROR);
        return m;
    }

    private static BigDecimal amount(BigDecimal v, String what) {
        if (v == null) return BigDecimal.ZERO;
        if (v.signum() < 0) throw new AfriException(what + " cannot be negative", ResponseEnum.VALIDATION_ERROR);
        return v;
    }

    private static <T> BigDecimal sum(List<T> rows, java.util.function.Function<T, BigDecimal> f) {
        return rows.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String money(BigDecimal v) {
        return String.format("%,.0f", v);
    }
}
