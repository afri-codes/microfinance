package tz.com.microfinace.kyc.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.entities.IdType;
import tz.com.microfinace.customer.entities.OnboardingChannel;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.dto.*;
import tz.com.microfinace.kyc.entities.*;
import tz.com.microfinace.kyc.repositories.KycProfileRepository;
import tz.com.microfinace.kyc.repositories.ScreeningResultRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class KycServiceImplTest {
    @Mock KycProfileRepository profileRepository;
    @Mock ScreeningResultRepository screeningResults;
    @Mock CustomerService customerService;
    @Mock ScreeningService screeningService;
    @Mock FileService fileService;
    List<IdentityVerifier> verifiers = new ArrayList<>();
    KycServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext onboarder = ctx();   // created the customer
    private final AuthContext officer = ctx();     // collects documents and submits
    private final AuthContext kycOfficer = ctx();  // checker
    private final AuthContext mlro = ctx();        // second checker for EDD
    private CustomerKycView customer;
    private KycProfile stored;
    private final List<ScreeningResult> hits = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new KycServiceImpl(profileRepository, screeningResults, customerService, screeningService, fileService, verifiers);
        customer = view(CustomerType.INDIVIDUAL);
        when(customerService.getForKyc(eq(tenantId), any())).thenAnswer(inv -> customer);
        when(profileRepository.findByTenantIdAndCustomerId(eq(tenantId), any())).thenAnswer(inv -> Optional.ofNullable(stored));
        when(profileRepository.save(any())).thenAnswer(inv -> stored = inv.getArgument(0));
        when(fileService.getFileById(any(), any())).thenReturn(new Upload());
        when(screeningService.screen(any())).thenReturn(hits);
    }

    @Test
    void submissionNeedsTheTiersDocumentsAndFlagsTheMissingIdServiceForManualCheck() {
        assertThatThrownBy(() -> service.submit(customer.id(), new KycSubmitRequest(KycTier.STANDARD, null), officer))
                .hasMessageContaining("Missing documents for STANDARD KYC: [NATIONAL_ID_OR_PASSPORT, PASSPORT_PHOTO, PROOF_OF_ADDRESS]");

        KycProfileResponse submitted = submitStandard();

        assertThat(submitted.getStatus()).isEqualTo(KycStatus.SUBMITTED);
        assertThat(submitted.getRiskLevel()).isEqualTo(RiskLevel.LOW);
        assertThat(submitted.getMissingDocuments()).isEmpty();
        assertThat(submitted.getChecks()).singleElement().satisfies(c -> {
            assertThat(c.getCheckType()).isEqualTo(CheckType.NATIONAL_ID);
            assertThat(c.getResult()).isEqualTo(CheckResult.UNAVAILABLE);
        });
        verify(customerService).updateKycStatus(tenantId, customer.id(), "SUBMITTED");
    }

    @Test
    void neitherTheCustomersCreatorNorTheSubmitterCanApprove() {
        submitStandard();
        assertThatThrownBy(() -> service.approve(customer.id(), null, onboarder)).hasMessageContaining("You onboarded this customer");
        assertThatThrownBy(() -> service.approve(customer.id(), null, officer)).hasMessage("You submitted this KYC, so you cannot approve it");
        assertThatThrownBy(() -> service.recordCheck(customer.id(), manualIdCheck(), officer)).hasMessageContaining("You submitted this KYC");
    }

    @Test
    void approvalNeedsAVerifiedIdThenActivatesTheCustomerAndSetsTheReviewDate() {
        submitStandard();
        assertThatThrownBy(() -> service.approve(customer.id(), null, kycOfficer)).hasMessageContaining("national ID is not verified");

        service.recordCheck(customer.id(), manualIdCheck(), kycOfficer);
        KycProfileResponse approved = service.approve(customer.id(), "All in order", kycOfficer);

        assertThat(approved.getStatus()).isEqualTo(KycStatus.APPROVED);
        assertThat(approved.getApprovedBy()).isEqualTo(kycOfficer.userId());
        assertThat(approved.getDocuments()).allSatisfy(d -> assertThat(d.getStatus()).isEqualTo(DocumentStatus.ACCEPTED));
        // ID card expires in 18 months, before the 2-year STANDARD cycle: the review comes then
        assertThat(approved.getNextReviewDate()).isEqualTo(LocalDate.now().plusMonths(18));
        verify(customerService).activateAfterKyc(tenantId, customer.id(), kycOfficer.userId());
    }

    @Test
    void openScreeningAlertsBlockApproval() {
        submitStandard();
        service.recordCheck(customer.id(), manualIdCheck(), kycOfficer);
        hits.add(hit(ScreeningStatus.POTENTIAL, ListCategory.SANCTION));
        assertThatThrownBy(() -> service.approve(customer.id(), null, kycOfficer)).hasMessageContaining("Open screening alerts");
        hits.clear();
        hits.add(hit(ScreeningStatus.TRUE_MATCH, ListCategory.SANCTION));
        assertThatThrownBy(() -> service.approve(customer.id(), null, kycOfficer)).hasMessageContaining("Confirmed sanctions or blacklist match");
    }

    @Test
    void confirmedPepNeedsEnhancedKycAndTwoDifferentApprovers() {
        hits.add(hit(ScreeningStatus.TRUE_MATCH, ListCategory.PEP));
        addStandardDocuments();
        assertThatThrownBy(() -> service.submit(customer.id(), new KycSubmitRequest(KycTier.STANDARD, null), officer))
                .hasMessageContaining("high risk: submit at the ENHANCED tier");
        assertThatThrownBy(() -> service.submit(customer.id(), new KycSubmitRequest(KycTier.ENHANCED, null), officer))
                .hasMessageContaining("source of funds");
        KycProfileResponse submitted = service.submit(customer.id(), new KycSubmitRequest(KycTier.ENHANCED, "Salary and rental income"), officer);
        assertThat(submitted.getRiskLevel()).isEqualTo(RiskLevel.HIGH);
        service.recordCheck(customer.id(), manualIdCheck(), kycOfficer);

        KycProfileResponse first = service.approve(customer.id(), null, kycOfficer);
        assertThat(first.getStatus()).isEqualTo(KycStatus.UNDER_REVIEW);
        verify(customerService, never()).activateAfterKyc(any(), any(), any());
        assertThatThrownBy(() -> service.approveEnhanced(customer.id(), null, kycOfficer)).hasMessage("The second approval must come from a different person");

        KycProfileResponse approved = service.approveEnhanced(customer.id(), "EDD complete", mlro);
        assertThat(approved.getStatus()).isEqualTo(KycStatus.APPROVED);
        assertThat(approved.getNextReviewDate()).isEqualTo(LocalDate.now().plusYears(1));
    }

    @Test
    void rejectionAndReturnNeedAReasonAndUpdateTheCustomer() {
        submitStandard();
        assertThatThrownBy(() -> service.reject(customer.id(), " ", kycOfficer)).hasMessage("A reason must be given");
        KycProfileResponse returned = service.returnForCorrection(customer.id(), "Photo is blurred", kycOfficer);
        assertThat(returned.getStatus()).isEqualTo(KycStatus.RETURNED);
        assertThat(returned.getDecisionReason()).isEqualTo("Photo is blurred");
        verify(customerService).updateKycStatus(tenantId, customer.id(), "RETURNED");
    }

    @Test
    void documentsMustBeTheInstitutionsOwnFilesAndCurrent() {
        when(fileService.getFileById(any(), any())).thenReturn(null);
        assertThatThrownBy(() -> service.addDocument(customer.id(), doc(DocumentType.PASSPORT_PHOTO, null), officer))
                .hasMessageContaining("File not found");
        when(fileService.getFileById(any(), any())).thenReturn(new Upload());
        assertThatThrownBy(() -> service.addDocument(customer.id(), doc(DocumentType.NATIONAL_ID_OR_PASSPORT, LocalDate.now()), officer))
                .hasMessage("This document has expired");
    }

    @Test
    void jointCustomerIsClearedThroughItsHoldersKyc() {
        customer = view(CustomerType.JOINT);
        KycProfileResponse submitted = service.submit(customer.id(), new KycSubmitRequest(KycTier.STANDARD, null), officer);
        assertThat(submitted.getChecks()).isEmpty(); // no own ID check or documents
        assertThatThrownBy(() -> service.approve(customer.id(), null, kycOfficer)).hasMessage("Every joint holder needs approved KYC first");
    }

    private KycProfileResponse submitStandard() {
        addStandardDocuments();
        return service.submit(customer.id(), new KycSubmitRequest(KycTier.STANDARD, null), officer);
    }

    private void addStandardDocuments() {
        service.addDocument(customer.id(), doc(DocumentType.NATIONAL_ID_OR_PASSPORT, LocalDate.now().plusMonths(18)), officer);
        service.addDocument(customer.id(), doc(DocumentType.PASSPORT_PHOTO, null), officer);
        service.addDocument(customer.id(), doc(DocumentType.PROOF_OF_ADDRESS, null), officer);
    }

    private static KycDocumentRequest doc(DocumentType type, LocalDate expiry) {
        return new KycDocumentRequest(type, UUID.randomUUID(), null, null, expiry);
    }

    private static ManualCheckRequest manualIdCheck() {
        return new ManualCheckRequest(CheckType.NATIONAL_ID, CheckResult.PASSED, "ID card seen and compared with NIDA slip");
    }

    private ScreeningResult hit(ScreeningStatus status, ListCategory category) {
        return new ScreeningResult(tenantId, customer.id(), UUID.randomUUID(), "LIST", "v1", category, "Asha Juma", BigDecimal.ONE, status,
                null, null, null);
    }

    private CustomerKycView view(CustomerType type) {
        UUID id = customer == null ? UUID.randomUUID() : customer.id();
        return new CustomerKycView(id, tenantId, "CU-1", type, CustomerStatus.PENDING_KYC, "Asha Juma", "Asha", null, "Juma", null,
                LocalDate.of(1990, 1, 1), IdType.NATIONAL_ID, "ID1", "+255712000001", OnboardingChannel.BRANCH, onboarder.userId(),
                type == CustomerType.JOINT ? Set.of(UUID.randomUUID(), UUID.randomUUID()) : Set.of());
    }

    private AuthContext ctx() {
        return new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    }
}
