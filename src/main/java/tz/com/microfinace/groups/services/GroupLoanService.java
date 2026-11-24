package tz.com.microfinace.groups.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.groups.entities.*;
import tz.com.microfinace.groups.repositories.*;
import tz.com.microfinace.loans.dto.ApplicationRequest;
import tz.com.microfinace.loans.dto.ApplicationResponse;
import tz.com.microfinace.loans.dto.DisbursementRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.entities.Guarantor;
import tz.com.microfinace.product.entities.RepaymentFrequency;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanPortfolio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static tz.com.microfinace.groups.services.GroupService.tenant;

/**
 * Group loans (BP-32 group loan cycle, FR-GRP-06). One group application with a loan application per member, after
 * the group endorsed the requests at a meeting; the group rules (attendance, no arrears, cycle limit, one group loan
 * at a time) leave members out with the reason; co-members stand as guarantors under the social guarantee; each
 * member's application then goes through the normal approval; disbursement is one batch. The scorecard tracks the
 * group's PAR, repayment and attendance and, at the end of a cycle, recommends the next cycle and graduations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GroupLoanService {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final GroupService groups;
    private final GroupMemberRepository memberRepository;
    private final GroupMeetingRepository meetingRepository;
    private final GroupLoanApplicationRepository applicationRepository;
    private final GroupFundEntryRepository fundRepository;
    private final LoanApplicationService loanApplications;
    private final LoanPortfolio loanPortfolio;
    private final CustomerService customerService;

    public record MemberRequest(UUID customerId, BigDecimal amount, String purpose, BigDecimal monthlyIncome, BigDecimal monthlyExpenses) {
    }

    public record GroupLoanRequest(UUID productId, Integer tenure, RepaymentFrequency frequency, UUID endorsementMeetingId, UUID endorsementFileId,
                                   List<MemberRequest> members) {
    }

    public record MemberStatus(UUID customerId, String name, BigDecimal amount, UUID applicationId, String applicationNo, String status, String excludedReason) {
    }

    public record View(GroupLoanApplication application, List<MemberStatus> members, BigDecimal requested, int included, int excluded) {
    }

    public record MemberScore(UUID customerId, String name, int cycles, BigDecimal lastPrincipal, int instalmentsDue, int paidOnTime, int attendancePercent,
                              int dpd, boolean graduate, BigDecimal nextCycleLimit) {
    }

    public record Scorecard(UUID groupId, String name, GroupType type, int cycleNo, int members, int activeLoans, BigDecimal outstanding, BigDecimal overdue,
                            BigDecimal par30, BigDecimal par30Percent, BigDecimal repaymentRatePercent, int attendancePercent, BigDecimal groupFund,
                            BigDecimal socialFund, String nextCycle, List<MemberScore> memberScores) {
    }

    @Transactional
    public View apply(UUID groupId, GroupLoanRequest r, AuthContext ctx) {
        CustomerGroup g = groups.find(groupId, ctx);
        if (g.getStatus() != GroupStatus.ACTIVE) throw new AfriException("The group is " + g.getStatus() + "; only a recognised group borrows", ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.productId() == null || r.tenure() == null || r.members() == null || r.members().isEmpty()) {
            throw new AfriException("Give the product, tenure and the members' requests", ResponseEnum.VALIDATION_ERROR);
        }
        endorsed(g, r, ctx);
        GroupSettings s = groups.settings(g.getTenantId());
        List<GroupMember> members = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId());
        List<LoanPortfolio.GroupMemberLoan> history = loanPortfolio.groupLoans(g.getTenantId(), g.getId(), LocalDate.now());
        Set<UUID> inArrears = new HashSet<>();
        loanPortfolio.overdueLoans(g.getTenantId()).forEach(o -> inArrears.add(o.customerId()));
        List<GroupMeeting> recent = meetingRepository.findByGroupIdAndKindOrderByMeetingDateDesc(g.getId(), GroupMeeting.Kind.REGULAR).stream()
                .filter(m -> m.getStatus() == GroupMeeting.Status.POSTED).limit(s.getAttendanceMeetings()).toList();

        GroupLoanApplication ga = new GroupLoanApplication();
        ga.setTenantId(g.getTenantId());
        ga.setGroupId(g.getId());
        ga.setReference(DocumentNumbers.next("GL", no -> false));
        ga.setCycleNo(g.getCycleNo());
        ga.setProductId(r.productId());
        ga.setEndorsementMeetingId(r.endorsementMeetingId());
        ga.setEndorsementFileId(r.endorsementFileId());
        ga.setMembers("[]");
        ga.setCreatedBy(ctx.userId());
        ga = applicationRepository.save(ga);

        List<MemberStatus> out = new ArrayList<>();
        for (MemberRequest mr : r.members()) {
            GroupMember m = members.stream().filter(x -> x.getCustomerId().equals(mr.customerId())).findFirst().orElse(null);
            String name = m == null ? String.valueOf(mr.customerId()) : m.getDisplayName();
            String reason = m == null ? "not a member of the group"
                    : mr.amount() == null || mr.amount().signum() <= 0 ? "no amount requested"
                    : eligibility(g, s, m, mr, history, inArrears, recent);
            if (reason != null) {
                out.add(new MemberStatus(mr.customerId(), name, mr.amount(), null, null, "EXCLUDED", reason));
                continue;
            }
            ApplicationRequest req = new ApplicationRequest(mr.customerId(), r.productId(), g.getBranchId(), mr.amount(), r.tenure(),
                    r.frequency() == null ? RepaymentFrequency.MONTHLY : r.frequency(), null, mr.purpose() == null ? "Group loan " + g.getName() : mr.purpose(),
                    mr.monthlyIncome(), mr.monthlyExpenses(), BigDecimal.ZERO, guarantors(g, m, members, mr.amount()), List.of(), List.of());
            try {
                ApplicationResponse a = loanApplications.create(req, ctx);
                loanApplications.linkToGroup(a.getId(), g.getId(), ga.getId(), ctx);
                out.add(new MemberStatus(mr.customerId(), name, mr.amount(), a.getId(), a.getApplicationNo(), a.getStatus().name(), null));
            } catch (AfriException e) {
                out.add(new MemberStatus(mr.customerId(), name, mr.amount(), null, null, "EXCLUDED", e.getMessage()));
            }
        }
        if (out.stream().allMatch(x -> x.applicationId() == null)) {
            throw new AfriException("No member is eligible: " + String.join("; ", out.stream().map(x -> x.name() + ": " + x.excludedReason()).toList()),
                    ResponseEnum.VALIDATION_ERROR);
        }
        ga.setMembers(JSON.writeValueAsString(out));
        ga = applicationRepository.save(ga);
        log.info("Group loan application {} for {}: {} member(s), {} left out", ga.getReference(), g.getGroupNo(),
                out.stream().filter(x -> x.applicationId() != null).count(), out.stream().filter(x -> x.applicationId() == null).count());
        return view(ga, ctx);
    }

    /** The group endorsed its members' requests at a meeting with minutes, or in uploaded minutes (BP-32 step 2). */
    private void endorsed(CustomerGroup g, GroupLoanRequest r, AuthContext ctx) {
        if (r.endorsementMeetingId() != null) {
            GroupMeeting m = meetingRepository.findByIdAndTenantId(r.endorsementMeetingId(), g.getTenantId())
                    .orElseThrow(() -> new AfriException("Endorsement meeting not found", ResponseEnum.NOT_FOUND));
            if (!m.getGroupId().equals(g.getId()) || m.getStatus() == GroupMeeting.Status.OPEN || m.getStatus() == GroupMeeting.Status.SUBMITTED) {
                throw new AfriException("The endorsement is a confirmed meeting of this group", ResponseEnum.VALIDATION_ERROR);
            }
            if (m.getMeetingDate().isBefore(LocalDate.now().minusDays(60))) throw new AfriException("The endorsement is older than 60 days", ResponseEnum.VALIDATION_ERROR);
        } else if (r.endorsementFileId() == null) {
            throw new AfriException("Give the meeting where the group endorsed the requests, or upload its minutes", ResponseEnum.VALIDATION_ERROR);
        }
    }

    /** The group rules for one member (BP-32 step 3); null when eligible. */
    private String eligibility(CustomerGroup g, GroupSettings s, GroupMember m, MemberRequest mr, List<LoanPortfolio.GroupMemberLoan> history,
                               Set<UUID> inArrears, List<GroupMeeting> recent) {
        if (g.getType() != GroupType.VSLA && m.getGuaranteeSignedAt() == null) return "has not signed the social guarantee";
        if (inArrears.contains(m.getCustomerId())) return "is in arrears on a loan";
        List<LoanPortfolio.GroupMemberLoan> mine = history.stream().filter(l -> l.customerId().equals(m.getCustomerId())).toList();
        if (mine.stream().anyMatch(l -> "ACTIVE".equals(l.status()))) return "already has a group loan running";
        int attendance = attendance(recent, m.getCustomerId());
        if (!recent.isEmpty() && attendance < s.getMinAttendancePercent()) {
            return "attended " + attendance + "% of the last " + recent.size() + " meetings (at least " + s.getMinAttendancePercent() + "%)";
        }
        BigDecimal limit = nextLimit(s, mine);
        if (limit != null && mr.amount().compareTo(limit) > 0) {
            return "asks " + mr.amount().toPlainString() + "; after the last cycle the limit is " + limit.toPlainString();
        }
        return null;
    }

    /** Co-members stand as guarantors under the social guarantee: the officials first, then the longest-standing members. */
    private List<Guarantor> guarantors(CustomerGroup g, GroupMember borrower, List<GroupMember> members, BigDecimal amount) {
        if (g.getType() == GroupType.VSLA) return List.of();
        List<GroupMember> others = new ArrayList<>(members.stream().filter(x -> !x.getCustomerId().equals(borrower.getCustomerId()) && x.getGuaranteeSignedAt() != null).toList());
        others.sort(Comparator.comparing((GroupMember x) -> x.getRole() == MemberRole.MEMBER).thenComparing(GroupMember::getJoinedOn));
        List<Guarantor> out = new ArrayList<>();
        BigDecimal share = amount.divide(BigDecimal.valueOf(Math.max(1, Math.min(2, others.size()))), 0, RoundingMode.UP);
        for (GroupMember o : others.stream().limit(2).toList()) {
            CustomerContactView c = customerService.getContact(g.getTenantId(), o.getCustomerId());
            out.add(new Guarantor(o.getCustomerId(), o.getDisplayName(), c.phone(), null, "Group member (social guarantee)", share, true));
        }
        return out;
    }

    @Transactional
    public View submit(UUID id, AuthContext ctx) {
        GroupLoanApplication ga = find(id, ctx);
        if (ga.getStatus() != GroupLoanApplication.Status.DRAFTED) throw new AfriException("The group application is " + ga.getStatus(), ResponseEnum.VALIDATION_ERROR);
        for (MemberStatus m : members(ga)) {
            if (m.applicationId() == null) continue;
            if (!"DRAFT".equals(loanApplications.get(m.applicationId(), ctx).getStatus().name())) continue;
            loanApplications.submit(m.applicationId(), ctx);
        }
        ga.setStatus(GroupLoanApplication.Status.SUBMITTED);
        return view(applicationRepository.save(ga), ctx);
    }

    /** One batch: each accepted member's payout requested on the same channel (BP-32 step 5); authorised by someone else. */
    @Transactional
    public View requestDisbursement(UUID id, Channel channel, String reference, AuthContext ctx) {
        GroupLoanApplication ga = find(id, ctx);
        int n = 0;
        for (MemberStatus m : members(ga)) {
            if (m.applicationId() == null || !"ACCEPTED".equals(loanApplications.get(m.applicationId(), ctx).getStatus().name())) continue;
            loanApplications.requestDisbursement(m.applicationId(), new DisbursementRequest(channel,
                    reference == null || reference.isBlank() ? null : reference.trim() + "-" + m.applicationNo()), ctx);
            n++;
        }
        if (n == 0) throw new AfriException("No member's loan is accepted and waiting for payout", ResponseEnum.VALIDATION_ERROR);
        return view(ga, ctx);
    }

    @Transactional
    public View authoriseDisbursement(UUID id, AuthContext ctx) {
        GroupLoanApplication ga = find(id, ctx);
        int n = 0;
        for (MemberStatus m : members(ga)) {
            if (m.applicationId() == null || !"DISBURSEMENT_PENDING".equals(loanApplications.get(m.applicationId(), ctx).getStatus().name())) continue;
            loanApplications.authoriseDisbursement(m.applicationId(), ctx);
            n++;
        }
        if (n == 0) throw new AfriException("No member's payout waits for authorisation", ResponseEnum.VALIDATION_ERROR);
        boolean all = members(ga).stream().filter(m -> m.applicationId() != null)
                .allMatch(m -> Set.of("DISBURSED", "REJECTED", "CANCELLED", "EXPIRED", "DECLINED").contains(loanApplications.get(m.applicationId(), ctx).getStatus().name()));
        if (all) {
            ga.setStatus(GroupLoanApplication.Status.DISBURSED);
            ga.setDisbursedAt(LocalDateTime.now());
            applicationRepository.save(ga);
        }
        log.info("Group loan {}: {} member loan(s) paid out", ga.getReference(), n);
        return view(ga, ctx);
    }

    /** Withdraws the group application: every member application not yet paid out is cancelled. */
    @Transactional
    public View cancel(UUID id, String reason, AuthContext ctx) {
        GroupLoanApplication ga = find(id, ctx);
        if (ga.getStatus() == GroupLoanApplication.Status.DISBURSED || ga.getStatus() == GroupLoanApplication.Status.CANCELLED) {
            throw new AfriException("The group application is " + ga.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        if (reason == null || reason.isBlank()) throw new AfriException("Say why", ResponseEnum.VALIDATION_ERROR);
        Set<String> open = Set.of("DRAFT", "SUBMITTED", "RECOMMENDED", "APPROVED", "ACCEPTED");
        for (MemberStatus m : members(ga)) {
            if (m.applicationId() != null && open.contains(loanApplications.get(m.applicationId(), ctx).getStatus().name())) {
                loanApplications.cancel(m.applicationId(), "Group application withdrawn: " + reason.trim(), ctx);
            }
        }
        ga.setStatus(GroupLoanApplication.Status.CANCELLED);
        return view(applicationRepository.save(ga), ctx);
    }

    @Transactional(readOnly = true)
    public View get(UUID id, AuthContext ctx) {
        return view(find(id, ctx), ctx);
    }

    @Transactional(readOnly = true)
    public List<GroupLoanApplication> ofGroup(UUID groupId, AuthContext ctx) {
        return applicationRepository.findByGroupIdOrderByCreatedAtDesc(groups.find(groupId, ctx).getId());
    }

    // ---------------------------------------------------------------- scorecard (BP-32 steps 6 and 7)

    @Transactional(readOnly = true)
    public Scorecard scorecard(UUID groupId, AuthContext ctx) {
        CustomerGroup g = groups.find(groupId, ctx);
        GroupSettings s = groups.settings(g.getTenantId());
        List<GroupMember> members = memberRepository.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(g.getId());
        List<LoanPortfolio.GroupMemberLoan> loans = loanPortfolio.groupLoans(g.getTenantId(), g.getId(), LocalDate.now());
        List<LoanPortfolio.GroupMemberLoan> active = loans.stream().filter(l -> "ACTIVE".equals(l.status())).toList();
        List<GroupMeeting> recent = meetingRepository.findByGroupIdAndKindOrderByMeetingDateDesc(g.getId(), GroupMeeting.Kind.REGULAR).stream()
                .filter(m -> m.getStatus() == GroupMeeting.Status.POSTED).limit(s.getAttendanceMeetings()).toList();
        BigDecimal outstanding = active.stream().map(LoanPortfolio.GroupMemberLoan::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal overdue = active.stream().map(LoanPortfolio.GroupMemberLoan::overdue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal par30 = active.stream().map(LoanPortfolio.GroupMemberLoan::principalOverdue30).reduce(BigDecimal.ZERO, BigDecimal::add);
        int due = loans.stream().mapToInt(LoanPortfolio.GroupMemberLoan::instalmentsDue).sum(), onTime = loans.stream().mapToInt(LoanPortfolio.GroupMemberLoan::paidOnTime).sum();
        int present = recent.stream().mapToInt(GroupMeeting::getPresentCount).sum(), expected = recent.stream().mapToInt(GroupMeeting::getMemberCount).sum();
        List<MemberScore> scores = new ArrayList<>();
        for (GroupMember m : members) {
            List<LoanPortfolio.GroupMemberLoan> mine = loans.stream().filter(l -> l.customerId().equals(m.getCustomerId())).toList();
            int mDue = mine.stream().mapToInt(LoanPortfolio.GroupMemberLoan::instalmentsDue).sum(), mOnTime = mine.stream().mapToInt(LoanPortfolio.GroupMemberLoan::paidOnTime).sum();
            int att = attendance(recent, m.getCustomerId());
            int dpd = mine.stream().mapToInt(LoanPortfolio.GroupMemberLoan::dpd).max().orElse(0);
            long completed = mine.stream().filter(l -> !"ACTIVE".equals(l.status())).count();
            // graduation to individual lending: two clean cycles, every instalment on time, steady attendance
            boolean graduate = completed >= 2 && mDue > 0 && mOnTime == mDue && att >= 90 && dpd == 0;
            scores.add(new MemberScore(m.getCustomerId(), m.getDisplayName(), mine.size(), mine.stream().map(LoanPortfolio.GroupMemberLoan::principal)
                    .reduce((a, b) -> b).orElse(null), mDue, mOnTime, att, dpd, graduate, nextLimit(s, mine)));
        }
        BigDecimal parPct = outstanding.signum() == 0 ? BigDecimal.ZERO : par30.multiply(BigDecimal.valueOf(100)).divide(outstanding, 2, RoundingMode.HALF_UP);
        BigDecimal rate = due == 0 ? null : BigDecimal.valueOf(onTime * 100L).divide(BigDecimal.valueOf(due), 2, RoundingMode.HALF_UP);
        int attendance = expected == 0 ? 0 : (int) Math.round(present * 100.0 / expected);
        String next = !active.isEmpty() ? "cycle " + g.getCycleNo() + " running"
                : parPct.signum() == 0 && (rate == null || rate.compareTo(BigDecimal.valueOf(95)) >= 0) && attendance >= s.getMinAttendancePercent()
                ? "eligible for cycle " + (g.getCycleNo() + 1) + " with up to " + s.getNextCycleIncreasePercent() + "% more per member"
                : "review before the next cycle: PAR30 " + parPct + "%, repayment " + rate + "%, attendance " + attendance + "%";
        return new Scorecard(g.getId(), g.getName(), g.getType(), g.getCycleNo(), members.size(), active.size(), outstanding, overdue, par30, parPct, rate, attendance,
                fundRepository.balance(g.getId(), GroupFundEntry.Fund.GROUP_SAVINGS), fundRepository.balance(g.getId(), GroupFundEntry.Fund.SOCIAL), next, scores);
    }

    /** After a clean cycle a member may borrow more than last time; after a late one, no more than last time. */
    private static BigDecimal nextLimit(GroupSettings s, List<LoanPortfolio.GroupMemberLoan> mine) {
        LoanPortfolio.GroupMemberLoan last = mine.stream().filter(l -> !"ACTIVE".equals(l.status()))
                .max(Comparator.comparing(LoanPortfolio.GroupMemberLoan::disbursedOn)).orElse(null);
        if (last == null) return null; // first cycle: the product's limits apply
        boolean clean = last.instalmentsDue() == last.paidOnTime();
        return clean ? last.principal().multiply(BigDecimal.valueOf(100 + s.getNextCycleIncreasePercent())).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN)
                : last.principal();
    }

    private static int attendance(List<GroupMeeting> meetings, UUID customerId) {
        long held = meetings.stream().filter(m -> m.getLines().stream().anyMatch(l -> l.getCustomerId().equals(customerId))).count();
        long present = meetings.stream().filter(m -> m.getLines().stream().anyMatch(l -> l.getCustomerId().equals(customerId) && l.isPresent())).count();
        return held == 0 ? 100 : (int) Math.round(present * 100.0 / held);
    }

    private View view(GroupLoanApplication ga, AuthContext ctx) {
        List<MemberStatus> refreshed = new ArrayList<>();
        for (MemberStatus m : members(ga)) {
            if (m.applicationId() == null) {
                refreshed.add(m);
                continue;
            }
            ApplicationResponse a = loanApplications.get(m.applicationId(), ctx);
            refreshed.add(new MemberStatus(m.customerId(), m.name(), a.getAmount(), m.applicationId(), m.applicationNo(), a.getStatus().name(), null));
        }
        return new View(ga, refreshed, refreshed.stream().filter(x -> x.applicationId() != null).map(MemberStatus::amount).reduce(BigDecimal.ZERO, BigDecimal::add),
                (int) refreshed.stream().filter(x -> x.applicationId() != null).count(), (int) refreshed.stream().filter(x -> x.applicationId() == null).count());
    }

    private List<MemberStatus> members(GroupLoanApplication ga) {
        return JSON.readValue(ga.getMembers(), new TypeReference<List<MemberStatus>>() {
        });
    }

    private GroupLoanApplication find(UUID id, AuthContext ctx) {
        return applicationRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Group application not found", ResponseEnum.NOT_FOUND));
    }
}
