package tz.com.microfinace.groups.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.entities.CustomerSegment;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.groups.entities.*;
import tz.com.microfinace.groups.repositories.*;
import tz.com.microfinace.loans.dto.ApplicationRequest;
import tz.com.microfinace.loans.dto.ApplicationResponse;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.savings.dto.SavingsAccountResponse;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GroupsTest {
    final UUID tenantId = UUID.randomUUID(), branch = UUID.randomUUID();
    final AuthContext officer = ctx(), manager = ctx(), teller = ctx();
    final Map<UUID, CustomerGroup> groups = new LinkedHashMap<>();
    final Map<UUID, GroupMember> members = new LinkedHashMap<>();
    final Map<UUID, GroupMeeting> meetings = new LinkedHashMap<>();
    final Map<UUID, GroupFundEntry> funds = new LinkedHashMap<>();
    final Map<UUID, VslaCycle> cycles = new LinkedHashMap<>();
    final Map<UUID, VslaEntry> vsla = new LinkedHashMap<>();
    final Map<UUID, GroupLoanApplication> groupApps = new LinkedHashMap<>();
    final List<PostingService.Posting> postings = new ArrayList<>();
    final Map<UUID, CustomerStatus> customerStatus = new HashMap<>();
    GroupSettings settings;
    List<LoanPortfolio.GroupMemberLoan> loans = new ArrayList<>();
    List<LoanPortfolio.Overdue> overdue = new ArrayList<>();

    final CustomerGroupRepository groupRepo = mock(CustomerGroupRepository.class);
    final GroupMemberRepository memberRepo = mock(GroupMemberRepository.class);
    final GroupSettingsRepository settingsRepo = mock(GroupSettingsRepository.class);
    final GroupMeetingRepository meetingRepo = mock(GroupMeetingRepository.class);
    final GroupFundEntryRepository fundRepo = mock(GroupFundEntryRepository.class);
    final VslaCycleRepository cycleRepo = mock(VslaCycleRepository.class);
    final VslaEntryRepository vslaRepo = mock(VslaEntryRepository.class);
    final GroupLoanApplicationRepository groupAppRepo = mock(GroupLoanApplicationRepository.class);
    final CustomerService customerService = mock(CustomerService.class);
    final LoanPortfolio portfolio = mock(LoanPortfolio.class);
    final LoanService loanService = mock(LoanService.class);
    final LoanBook loanBook = mock(LoanBook.class);
    final SavingsService savingsService = mock(SavingsService.class);
    final SavingsDirectory savingsDirectory = mock(SavingsDirectory.class);
    final PostingService postingService = mock(PostingService.class);
    final OfferSms sms = mock(OfferSms.class);
    final FileService fileService = mock(FileService.class);
    final LoanApplicationService applications = mock(LoanApplicationService.class);
    final List<String> smsSent = new ArrayList<>();

    final GroupService groupService = new GroupService(groupRepo, memberRepo, settingsRepo, meetingRepo, fundRepo, customerService, mock(OrgUnitDirectory.class),
            fileService, mock(TenantService.class), portfolio);
    final MeetingService meetingService = new MeetingService(groupService, memberRepo, meetingRepo, fundRepo, cycleRepo, vslaRepo, portfolio, loanService, loanBook,
            savingsService, savingsDirectory, postingService, mock(GlAccountDirectory.class), mock(TellerCash.class), customerService, sms, fileService);
    final VslaService vslaService = new VslaService(groupService, memberRepo, cycleRepo, vslaRepo, groupRepo);
    final GroupLoanService groupLoans = new GroupLoanService(groupService, memberRepo, meetingRepo, groupAppRepo, fundRepo, applications, portfolio, customerService);

    GroupsTest() {
        stub(groupRepo, groups);
        when(groupRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(groups.get(i.getArgument(0))));
        stub(memberRepo, members);
        when(memberRepo.saveAll(any())).thenAnswer(i -> { for (GroupMember m : (Iterable<GroupMember>) i.getArgument(0)) memberRepo.save(m); return i.getArgument(0); });
        when(memberRepo.findByGroupIdAndLeftOnIsNullOrderByJoinedOn(any())).thenAnswer(i -> members.values().stream()
                .filter(m -> m.getGroupId().equals(i.getArgument(0)) && m.getLeftOn() == null).toList());
        when(memberRepo.findByTenantIdAndCustomerIdAndLeftOnIsNull(eq(tenantId), any())).thenAnswer(i -> members.values().stream()
                .filter(m -> m.getCustomerId().equals(i.getArgument(1)) && m.getLeftOn() == null).toList());
        when(settingsRepo.findByTenantId(tenantId)).thenAnswer(i -> Optional.ofNullable(settings));
        stub(meetingRepo, meetings);
        when(meetingRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(meetings.get(i.getArgument(0))));
        when(meetingRepo.findByGroupIdAndKindOrderByMeetingDateDesc(any(), any())).thenAnswer(i -> meetings.values().stream()
                .filter(m -> m.getGroupId().equals(i.getArgument(0)) && m.getKind() == i.getArgument(1))
                .sorted(Comparator.comparing(GroupMeeting::getMeetingDate).reversed()).toList());
        when(meetingRepo.existsByGroupIdAndMeetingDateAndKind(any(), any(), any())).thenAnswer(i -> meetings.values().stream()
                .anyMatch(m -> m.getGroupId().equals(i.getArgument(0)) && m.getMeetingDate().equals(i.getArgument(1)) && m.getKind() == i.getArgument(2)));
        stub(fundRepo, funds);
        when(fundRepo.balance(any(), any())).thenAnswer(i -> funds.values().stream()
                .filter(e -> e.getGroupId().equals(i.getArgument(0)) && e.getFund() == i.getArgument(1)).map(GroupFundEntry::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        stub(cycleRepo, cycles);
        when(cycleRepo.findFirstByGroupIdAndStatus(any(), any())).thenAnswer(i -> cycles.values().stream()
                .filter(c -> c.getGroupId().equals(i.getArgument(0)) && c.getStatus() == i.getArgument(1)).findFirst());
        when(cycleRepo.findByGroupIdOrderByCycleNoDesc(any())).thenAnswer(i -> cycles.values().stream().filter(c -> c.getGroupId().equals(i.getArgument(0)))
                .sorted(Comparator.comparingInt(VslaCycle::getCycleNo).reversed()).toList());
        stub(vslaRepo, vsla);
        when(vslaRepo.findByCycleIdOrderByCreatedAt(any())).thenAnswer(i -> vsla.values().stream().filter(e -> e.getCycleId().equals(i.getArgument(0))).toList());
        stub(groupAppRepo, groupApps);
        when(groupAppRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(groupApps.get(i.getArgument(0))));
        when(customerService.getForProducts(eq(tenantId), any())).thenAnswer(i -> new CustomerProductView(i.getArgument(1), tenantId, "CU-" + i.getArgument(1).toString().substring(0, 4),
                "Member " + i.getArgument(1).toString().substring(0, 4), CustomerType.INDIVIDUAL, customerStatus.getOrDefault(i.getArgument(1), CustomerStatus.ACTIVE),
                CustomerSegment.BUSINESS_OWNER, LocalDate.of(1990, 1, 1), branch, null, Set.of()));
        when(customerService.getContact(eq(tenantId), any())).thenAnswer(i -> new CustomerContactView(i.getArgument(1), "CU", "Member", "Member", "+255754000111", null, "en",
                CustomerStatus.ACTIVE));
        when(fileService.getFileById(any(), any())).thenReturn(new Upload());
        when(sms.configured()).thenReturn(true);
        doAnswer(i -> smsSent.add(i.getArgument(1))).when(sms).send(any(), any());
        when(portfolio.groupLoans(eq(tenantId), any(), any())).thenAnswer(i -> loans);
        when(portfolio.overdueLoans(tenantId)).thenAnswer(i -> overdue);
        when(loanBook.channel(any(), any(), any(), any(), anyBoolean(), any(), any())).thenAnswer(i -> new LoanBook.ChannelLeg("1130", branch, null));
        when(postingService.post(any())).thenAnswer(i -> { postings.add(i.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
    }

    private CustomerGroup group(GroupType type, int size) {
        CustomerGroup g = groupService.create(new GroupService.GroupRequest("Upendo Women " + type, type, branch, null, officer.userId(), "Church hall", null, null,
                DayOfWeek.TUESDAY, MeetingFrequency.MONTHLY, "TZS"), officer);
        for (int k = 0; k < size; k++) groupService.addMember(g.getId(), UUID.randomUUID(), officer);
        return g;
    }

    private List<UUID> ids(CustomerGroup g) {
        return members.values().stream().filter(m -> m.getGroupId().equals(g.getId())).map(GroupMember::getCustomerId).toList();
    }

    /** Officials, constitution, one training, guarantee, recognition. */
    private void recognise(CustomerGroup g) {
        List<UUID> c = ids(g);
        groupService.officials(g.getId(), List.of(new GroupService.Official(c.get(0), MemberRole.CHAIR, LocalDate.now().plusYears(1)),
                new GroupService.Official(c.get(1), MemberRole.TREASURER, LocalDate.now().plusYears(1)),
                new GroupService.Official(c.get(2), MemberRole.SECRETARY, LocalDate.now().plusYears(1))), officer);
        groupService.constitution(g.getId(), UUID.randomUUID(), officer);
        GroupMeeting t = meetingService.open(g.getId(), LocalDate.now().minusDays(7), GroupMeeting.Kind.TRAINING, officer);
        meetingService.record(t.getId(), new MeetingService.RecordRequest(c.stream().map(id -> line(id, true)).toList(), null, null, null, null), officer);
        meetingService.submit(t.getId(), officer);
        if (g.getType() != GroupType.VSLA) groupService.signGuarantee(g.getId(), null, officer);
        groupService.recognise(g.getId(), "Visited the group", manager);
    }

    private static MeetingService.LineInput line(UUID id, boolean present) {
        return new MeetingService.LineInput(id, present, false, null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void aGroupIsRecognisedOnlyWhenItMeetsTheFormationRules() {
        settings = new GroupSettings();
        settings.setTenantId(tenantId);
        settings.setMaxMembers(6);
        CustomerGroup g = group(GroupType.SOLIDARITY, 5);
        UUID inactive = UUID.randomUUID();
        customerStatus.put(inactive, CustomerStatus.PENDING_KYC);
        assertThatThrownBy(() -> groupService.addMember(g.getId(), inactive, officer)).hasMessageContaining("Only active, onboarded customers");
        assertThatThrownBy(() -> groupService.addMember(g.getId(), ids(g).get(0), officer)).hasMessageContaining("already a member");
        CustomerGroup other = group(GroupType.SOLIDARITY, 0);
        assertThatThrownBy(() -> groupService.addMember(other.getId(), ids(g).get(0), officer)).hasMessageContaining("one borrowing group at a time");
        groupService.addMember(g.getId(), UUID.randomUUID(), officer);
        assertThatThrownBy(() -> groupService.addMember(g.getId(), UUID.randomUUID(), officer)).hasMessageContaining("most members allowed (6)");

        assertThat(groupService.view(g.getId(), officer).recognitionChecks()).anySatisfy(c -> assertThat(c).contains("no chair elected"))
                .anySatisfy(c -> assertThat(c).contains("constitution")).anySatisfy(c -> assertThat(c).contains("0 of 1 training"))
                .anySatisfy(c -> assertThat(c).contains("social guarantee not signed"));
        assertThatThrownBy(() -> groupService.recognise(g.getId(), null, officer)).hasMessage("You cannot approve a change you made");
        assertThatThrownBy(() -> groupService.recognise(g.getId(), null, manager)).hasMessageContaining("cannot be recognised yet");
        recognise(g);
        assertThat(g.getStatus()).isEqualTo(GroupStatus.ACTIVE);
        assertThat(g.getFormedOn()).isEqualTo(LocalDate.now());
    }

    @Test
    void aMeetingCollectsCoversAShortfallFromTheGroupFundAndPostsThroughTheClearingAccount() {
        CustomerGroup g = group(GroupType.SOLIDARITY, 5);
        recognise(g);
        settings = new GroupSettings();
        settings.setTenantId(tenantId);
        settings.setGroupFundPerMeeting(new BigDecimal("2000"));
        settings.setAbsenceFine(new BigDecimal("1000"));
        settings.setSavingsPerMeeting(new BigDecimal("5000"));
        List<UUID> c = ids(g);
        // members 0 and 1 have group loans with 50,000 due; member 1 pays 30,000
        for (int k = 0; k < 2; k++) {
            loans.add(new LoanPortfolio.GroupMemberLoan(UUID.randomUUID(), "LN-" + k, c.get(k), "TZS", "ACTIVE", 0, new BigDecimal("300000"), new BigDecimal("280000"),
                    new BigDecimal("50000"), BigDecimal.ZERO, BigDecimal.ZERO, 1, 1, LocalDate.now().minusMonths(1), LocalDate.now().plusMonths(5)));
        }
        GroupFundEntry seed = new GroupFundEntry(); // the fund held 15,000 before
        seed.setGroupId(g.getId()); seed.setTenantId(tenantId); seed.setFund(GroupFundEntry.Fund.GROUP_SAVINGS); seed.setAmount(new BigDecimal("15000"));
        seed.setBranchId(branch); seed.setCurrency("TZS"); seed.setNarration("opening");
        fundRepo.save(seed);
        when(savingsDirectory.openAccountsOf(eq(tenantId), any())).thenAnswer(i -> List.of(UUID.nameUUIDFromBytes(i.getArgument(1).toString().getBytes())));
        when(savingsService.getAccount(any(), any())).thenAnswer(i -> { SavingsAccountResponse a = new SavingsAccountResponse(); a.setCurrency("TZS"); return a; });

        MeetingService.Sheet sheet = meetingService.sheet(g.getId(), LocalDate.now(), officer);
        assertThat(sheet.repaymentDue()).isEqualByComparingTo("100000");
        assertThat(sheet.members()).filteredOn(m -> m.customerId().equals(c.get(0))).singleElement().satisfies(m -> assertThat(m.savingsDue()).isEqualByComparingTo("5000"));
        GroupMeeting m = meetingService.open(g.getId(), LocalDate.now(), GroupMeeting.Kind.REGULAR, officer);
        List<MeetingService.LineInput> lines = new ArrayList<>();
        lines.add(new MeetingService.LineInput(c.get(0), true, false, new BigDecimal("50000"), null, new BigDecimal("5000"), new BigDecimal("2000"), null, null, null, null, null, null));
        lines.add(new MeetingService.LineInput(c.get(1), true, false, new BigDecimal("30000"), new BigDecimal("5000"), null, new BigDecimal("2000"), null, null, null, null, null, null));
        lines.add(line(c.get(2), true));
        lines.add(line(c.get(3), false)); // absent: fined
        lines.add(line(c.get(4), true));
        assertThatThrownBy(() -> meetingService.submit(m.getId(), officer)).hasMessageContaining("Record the minutes");
        meetingService.record(m.getId(), new MeetingService.RecordRequest(lines, "Loans reviewed; member 2 short after a sick child", null, null, null), officer);
        meetingService.submit(m.getId(), officer);

        MeetingLine short2 = m.getLines().stream().filter(l -> l.getCustomerId().equals(c.get(1))).findFirst().orElseThrow();
        assertThat(short2.getGroupFundCover()).as("15,000 short after the co-member's 5,000; the fund held 15,000 + 4,000 + 1,000 fine").isEqualByComparingTo("15000");
        assertThat(short2.getUncovered()).isZero();
        assertThat(m.getLines().stream().filter(l -> l.getCustomerId().equals(c.get(3))).findFirst().orElseThrow().getFine()).isEqualByComparingTo("1000");
        assertThat(m.getHandoverTotal()).isEqualByComparingTo("95000"); // 50,000 + 35,000 + 5,000 savings + 4,000 fund + 1,000 fine

        assertThatThrownBy(() -> meetingService.post(m.getId(), Channel.BANK, "DEP-1", teller)).hasMessageContaining("not CONFIRMED");
        meetingService.sendConfirmCode(m.getId(), officer);
        String code = smsSent.get(smsSent.size() - 1).substring(5, 11);
        assertThatThrownBy(() -> meetingService.confirm(m.getId(), "000000", null, officer)).hasMessageContaining("not right");
        meetingService.confirm(m.getId(), code, null, officer);
        assertThatThrownBy(() -> meetingService.post(m.getId(), Channel.BANK, "DEP-1", officer)).hasMessage("You cannot approve a change you made");
        meetingService.post(m.getId(), Channel.BANK, "DEP-1", teller);

        assertThat(postings.get(0).lines()).extracting(PostingService.Line::accountCode, PostingService.Line::debit, PostingService.Line::credit)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("1130", new BigDecimal("95000"), null), org.assertj.core.groups.Tuple.tuple("2480", null, new BigDecimal("95000")));
        PostingService.Posting fundsJournal = postings.get(1);
        assertThat(fundsJournal.lines()).extracting(PostingService.Line::accountCode).containsExactly("2480", "2470", "2470", "2480");
        verify(loanService).repay(eq(loans.get(0).loanId()), argThat((RepaymentRequest r) -> r.getAmount().compareTo(new BigDecimal("50000")) == 0
                && r.getChannel() == Channel.GROUP_MEETING), any(), eq(teller));
        verify(loanService).repay(eq(loans.get(1).loanId()), argThat((RepaymentRequest r) -> r.getAmount().compareTo(new BigDecimal("50000")) == 0), any(), eq(teller));
        verify(savingsService).deposit(any(), argThat((TransactionRequest t) -> t.getAmount().compareTo(new BigDecimal("5000")) == 0
                && t.getChannel() == tz.com.microfinace.savings.entities.Channel.GROUP_MEETING), any(), eq(teller));
        assertThat(fundRepo.balance(g.getId(), GroupFundEntry.Fund.GROUP_SAVINGS)).as("15,000 + 4,000 + 1,000 - 15,000").isEqualByComparingTo("5000");
        // the clearing account is back to zero: 95,000 in; 100,000 to loans + 5,000 savings + 5,000 to the fund - 15,000 from the fund out
        assertThat(m.getStatus()).isEqualTo(GroupMeeting.Status.POSTED);
    }

    @Test
    void aVslaCycleRecordsSharesLoansAndServiceChargesAndSharesOutTheBox() {
        CustomerGroup g = group(GroupType.VSLA, 5);
        recognise(g);
        assertThatThrownBy(() -> meetingService.open(g.getId(), LocalDate.now().minusDays(1), GroupMeeting.Kind.REGULAR, officer)).hasMessageContaining("Start the VSLA cycle first");
        vslaService.start(g.getId(), new VslaService.CycleRequest(new BigDecimal("2000"), 1, 5, new BigDecimal("500"), new BigDecimal("10"), 3,
                LocalDate.now().minusMonths(1), LocalDate.now().plusMonths(8)), officer);
        List<UUID> c = ids(g);
        // meeting 1: everyone buys 5 shares (10,000) and pays 500 social fund; member 0 borrows 20,000
        GroupMeeting m1 = meetingService.open(g.getId(), LocalDate.now().minusDays(2), GroupMeeting.Kind.REGULAR, officer);
        List<MeetingService.LineInput> l1 = new ArrayList<>();
        for (UUID id : c) l1.add(new MeetingService.LineInput(id, true, false, null, null, null, null, new BigDecimal("500"), null, null, 5,
                id.equals(c.get(0)) ? new BigDecimal("20000") : null, null));
        assertThatThrownBy(() -> meetingService.record(m1.getId(), new MeetingService.RecordRequest(List.of(new MeetingService.LineInput(c.get(1), true, false, null, null, null,
                null, null, null, null, 9, null, null)), "x", null, null, null), officer)).hasMessageContaining("1 to 5 shares");
        meetingService.record(m1.getId(), new MeetingService.RecordRequest(l1, "First meeting of the cycle", null, null, null), officer);
        meetingService.submit(m1.getId(), officer);
        meetingService.confirm(m1.getId(), null, UUID.randomUUID(), officer);
        meetingService.post(m1.getId(), null, null, teller);
        VslaService.Ledger after1 = vslaService.ledger(g.getId(), officer);
        assertThat(after1.boxCash()).isEqualByComparingTo("32500"); // 50,000 + 2,500 - 20,000
        assertThat(after1.loansOut()).isEqualByComparingTo("20000");

        // meeting 2: member 0 repays 22,000 (the loan plus a month's 10% charge)
        GroupMeeting m2 = meetingService.open(g.getId(), LocalDate.now().minusDays(1), GroupMeeting.Kind.REGULAR, officer);
        meetingService.record(m2.getId(), new MeetingService.RecordRequest(List.of(new MeetingService.LineInput(c.get(0), true, false, null, null, null, null, null, null, null,
                0, null, new BigDecimal("20000"))), "Repayment", null, null, null), officer);
        meetingService.submit(m2.getId(), officer);
        meetingService.confirm(m2.getId(), null, UUID.randomUUID(), officer);
        meetingService.post(m2.getId(), null, null, teller);
        assertThat(vslaService.ledger(g.getId(), officer).loansOut()).as("the service charge was added at meeting 2").isEqualByComparingTo("2000");
        assertThatThrownBy(() -> vslaService.shareOut(g.getId(), manager)).hasMessageContaining("Internal loans are still owed");

        GroupMeeting m3 = meetingService.open(g.getId(), LocalDate.now(), GroupMeeting.Kind.REGULAR, officer);
        meetingService.record(m3.getId(), new MeetingService.RecordRequest(List.of(new MeetingService.LineInput(c.get(0), true, false, null, null, null, null, null, null, null,
                0, null, new BigDecimal("2200"))), "Loan cleared", null, null, null), officer); // the charge also ran on the 2,000 still owed
        meetingService.submit(m3.getId(), officer);
        meetingService.confirm(m3.getId(), null, UUID.randomUUID(), officer);
        meetingService.post(m3.getId(), null, null, teller);
        assertThatThrownBy(() -> vslaService.shareOut(g.getId(), officer)).hasMessage("You cannot approve a change you made");
        VslaService.Ledger out = vslaService.shareOut(g.getId(), manager);
        // box 54,700 (50,000 shares + 2,500 social + 2,200 charges); the social fund 2,500 carries over; 52,200 over 25 shares = 2,088
        assertThat(out.shareValue()).isEqualByComparingTo("2088");
        assertThat(out.members()).allSatisfy(p -> assertThat(p.payout()).isEqualByComparingTo("10440"));
        assertThat(out.cycle().getStatus()).isEqualTo(VslaCycle.Status.SHARED_OUT);
        verifyNoInteractions(postingService); // a VSLA's money is its own
    }

    @Test
    void aGroupLoanLeavesOutMembersWhoBreakTheGroupRules() {
        CustomerGroup g = group(GroupType.SOLIDARITY, 5);
        recognise(g);
        List<UUID> c = ids(g);
        overdue.add(new LoanPortfolio.Overdue(UUID.randomUUID(), "LN-X", c.get(3), branch, null, "TZS", 12, new BigDecimal("5000"), new BigDecimal("50000")));
        loans.add(new LoanPortfolio.GroupMemberLoan(UUID.randomUUID(), "LN-OLD", c.get(4), "TZS", "CLOSED", 0, new BigDecimal("200000"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, 6, 6, LocalDate.now().minusMonths(7), LocalDate.now().minusMonths(1)));
        GroupMeeting endorsement = meetingService.open(g.getId(), LocalDate.now(), GroupMeeting.Kind.REGULAR, officer);
        meetingService.record(endorsement.getId(), new MeetingService.RecordRequest(c.stream().map(id -> line(id, !id.equals(c.get(2)))).toList(),
                "Members' loan requests endorsed", null, null, null), officer);
        meetingService.submit(endorsement.getId(), officer);
        meetingService.confirm(endorsement.getId(), null, UUID.randomUUID(), officer);
        meetingService.post(endorsement.getId(), Channel.CASH, null, teller);
        when(applications.create(any(), any())).thenAnswer(i -> {
            ApplicationResponse a = new ApplicationResponse();
            a.setId(UUID.randomUUID());
            a.setApplicationNo("LA-" + ((ApplicationRequest) i.getArgument(0)).getCustomerId().toString().substring(0, 4));
            a.setStatus(ApplicationStatus.DRAFT);
            a.setAmount(((ApplicationRequest) i.getArgument(0)).getAmount());
            return a;
        });
        when(applications.get(any(), any())).thenAnswer(i -> { ApplicationResponse a = new ApplicationResponse(); a.setStatus(ApplicationStatus.DRAFT); a.setAmount(new BigDecimal("1")); return a; });

        assertThatThrownBy(() -> groupLoans.apply(g.getId(), new GroupLoanService.GroupLoanRequest(UUID.randomUUID(), 6, null, null, null,
                List.of(new GroupLoanService.MemberRequest(c.get(0), new BigDecimal("300000"), null, null, null))), officer)).hasMessageContaining("endorsed");
        GroupLoanService.View v = groupLoans.apply(g.getId(), new GroupLoanService.GroupLoanRequest(UUID.randomUUID(), 6, null, endorsement.getId(), null, List.of(
                new GroupLoanService.MemberRequest(c.get(0), new BigDecimal("300000"), "Stock", new BigDecimal("600000"), new BigDecimal("200000")),
                new GroupLoanService.MemberRequest(c.get(2), new BigDecimal("300000"), null, null, null),
                new GroupLoanService.MemberRequest(c.get(3), new BigDecimal("300000"), null, null, null),
                new GroupLoanService.MemberRequest(c.get(4), new BigDecimal("300000"), null, null, null))), officer);

        assertThat(v.included()).isEqualTo(1);
        assertThat(v.members()).extracting(GroupLoanService.MemberStatus::excludedReason).containsExactly(null,
                "attended 0% of the last 1 meetings (at least 80%)", "is in arrears on a loan", "asks 300000; after the last cycle the limit is 250000");
        verify(applications).create(argThat((ApplicationRequest r) -> r.getGuarantors().size() == 2
                && r.getGuarantors().stream().allMatch(gu -> Boolean.TRUE.equals(gu.getAccepted()) && gu.getRelationship().contains("social guarantee"))), eq(officer));
        verify(applications).linkToGroup(any(), eq(g.getId()), eq(v.application().getId()), eq(officer));

        GroupLoanService.Scorecard s = groupLoans.scorecard(g.getId(), officer);
        assertThat(s.memberScores()).filteredOn(m -> m.customerId().equals(c.get(4))).singleElement().satisfies(m -> assertThat(m.nextCycleLimit()).isEqualByComparingTo("250000"));
    }

    private AuthContext ctx() {
        return new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    }

    @SuppressWarnings("unchecked")
    private static <T extends BaseEntity<UUID>> void stub(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(inv -> {
            T e = inv.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now().plusNanos(map.size() * 1000L));
            map.put(e.getId(), e);
            return e;
        });
        when(repo.findById(any())).thenAnswer(inv -> Optional.ofNullable(map.get(inv.getArgument(0))));
    }
}
