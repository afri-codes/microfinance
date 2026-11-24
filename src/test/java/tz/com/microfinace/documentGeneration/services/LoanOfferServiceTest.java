package tz.com.microfinace.documentGeneration.services;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.DocumentManagement.dto.FileMetaData;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.dto.LoanOfferResponse;
import tz.com.microfinace.documentGeneration.entities.LoanOffer;
import tz.com.microfinace.documentGeneration.entities.OfferStatus;
import tz.com.microfinace.documentGeneration.repositories.LoanOfferRepository;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.services.LoanOffers;
import tz.com.microfinace.notification.services.Notifier;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.product.services.ScheduleCalculator;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LoanOfferServiceTest {
    private final UUID tenantId = UUID.randomUUID(), applicationId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final AuthContext officer = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, LoanOffer> offers = new LinkedHashMap<>();
    private final Map<UUID, byte[]> files = new HashMap<>();
    private final List<String> sms = new ArrayList<>();
    private final LoanOfferRepository repository = mock(LoanOfferRepository.class);
    private final LoanOffers loanOffers = mock(LoanOffers.class);
    private final FileService fileService = mock(FileService.class);
    private final OfferSms offerSms = mock(OfferSms.class);
    private final CustomerService customerService = mock(CustomerService.class);
    private final tz.com.microfinace.documentGeneration.repositories.KeyFactsDeliveryRepository deliveries =
            mock(tz.com.microfinace.documentGeneration.repositories.KeyFactsDeliveryRepository.class);
    private final List<tz.com.microfinace.documentGeneration.entities.KeyFactsDelivery> delivered = new ArrayList<>();
    private String language = "sw";
    private LoanOfferService service;

    @BeforeEach
    void setUp() {
        TenantService tenants = mock(TenantService.class);
        TenantResponse tenant = new TenantResponse();
        tenant.setLegalName("Ziwa SACCOS");
        tenant.setContactPhone("+255 22 211 0000");
        when(tenants.getTenant(tenantId)).thenReturn(tenant);
        service = new LoanOfferService(repository, loanOffers, customerService, tenants, new KeyFactsBuilder(), fileService, mock(Notifier.class), offerSms, deliveries);
        when(deliveries.save(any())).thenAnswer(inv -> { delivered.add(inv.getArgument(0)); return inv.getArgument(0); });
        when(deliveries.existsByOfferId(any())).thenAnswer(inv -> delivered.stream().anyMatch(d -> d.getOfferId().equals(inv.getArgument(0))));
        when(deliveries.findByOfferIdOrderByCreatedAt(any())).thenAnswer(inv -> delivered.stream().filter(d -> d.getOfferId().equals(inv.getArgument(0))).toList());
        when(customerService.getContact(tenantId, customerId)).thenAnswer(inv -> new CustomerContactView(customerId, "CU-1", "Asha Juma", "Asha",
                "+255754111222", null, language, CustomerStatus.ACTIVE));
        when(loanOffers.terms(eq(tenantId), eq(applicationId), any())).thenAnswer(inv -> terms(inv.getArgument(2)));
        when(repository.save(any())).thenAnswer(inv -> {
            LoanOffer o = inv.getArgument(0);
            if (o.getId() == null) o.setId(UUID.randomUUID());
            offers.put(o.getId(), o);
            return o;
        });
        when(repository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(offers.get(inv.<UUID>getArgument(0))));
        when(repository.findByTenantIdAndApplicationIdOrderByCreatedAtDesc(tenantId, applicationId)).thenAnswer(inv -> List.copyOf(offers.values()));
        when(fileService.uploadFileBase64(any(), any(), any(), eq(officer))).thenAnswer(inv -> {
            Upload u = new Upload();
            u.setId(UUID.randomUUID());
            files.put(u.getId(), Base64.getDecoder().decode(inv.<String>getArgument(0)));
            return u;
        });
        when(fileService.downloadBase64File(any(), eq(officer))).thenAnswer(inv -> {
            FileMetaData m = new FileMetaData();
            m.setBytes(files.get(UUID.fromString(inv.getArgument(0))));
            return m;
        });
        when(offerSms.configured()).thenReturn(true);
        doAnswer(inv -> sms.add(inv.getArgument(1))).when(offerSms).send(any(), any());
    }

    @Test
    void anOfferIsSignedByTheCustomersCodeAndAcceptsTheApplication() throws Exception {
        LoanOfferResponse issued = service.issue(applicationId, null, officer);
        assertThat(issued.language()).isEqualTo("sw");
        assertThat(issued.keyFacts().totalPayable()).isEqualByComparingTo(issued.keyFacts().amount().add(issued.keyFacts().totalInterest())
                .add(issued.keyFacts().totalFees()));
        assertThat(text(files.get(issued.offerFileId()))).contains("BARUA YA OFA YA MKOPO", "JUMLA UTAKAYOLIPA", "Ziwa SACCOS", "Asha Juma");

        // BP-64: the key facts are explained in the customer's language, and that is recorded, before any signing
        assertThatThrownBy(() -> service.sendCode(issued.id(), officer)).hasMessageContaining("Explain the key facts");
        assertThat(service.script(issued.id(), officer)).startsWith("Huu ni muhtasari wa mkopo wako kutoka Ziwa SACCOS")
                .contains("Utalipa jumla ya TZS", "Malalamiko: piga +255 22 211 0000");
        assertThatThrownBy(() -> service.deliver(issued.id(), new tz.com.microfinace.documentGeneration.dto.DeliveryRequest(
                tz.com.microfinace.documentGeneration.entities.DeliveryChannel.READ_ALOUD, "en", null, null), officer)).hasMessageContaining("in sw");
        assertThatThrownBy(() -> service.deliver(issued.id(), new tz.com.microfinace.documentGeneration.dto.DeliveryRequest(
                tz.com.microfinace.documentGeneration.entities.DeliveryChannel.AUDIO_RECORDING, null, null, null), officer)).hasMessageContaining("recording");
        assertThat(service.deliver(issued.id(), new tz.com.microfinace.documentGeneration.dto.DeliveryRequest(
                tz.com.microfinace.documentGeneration.entities.DeliveryChannel.READ_ALOUD, null, null, "Read at the branch; customer asked about penalties"),
                officer)).singleElement().satisfies(d -> assertThat(d.getScriptSha256()).hasSize(64));

        service.sendCode(issued.id(), officer);
        String code = sms.get(0).replaceAll(".*namba (\\d{6}).*", "$1");
        assertThat(sms.get(0)).contains("ofa " + issued.offerNo(), "jumla ya kulipa TZS");
        assertThatThrownBy(() -> service.sendCode(issued.id(), officer)).hasMessageContaining("Wait a minute");
        assertThatThrownBy(() -> service.sign(issued.id(), code, false, "10.0.0.1", officer)).hasMessageContaining("understood the key facts");
        assertThatThrownBy(() -> service.sign(issued.id(), "000000", true, "10.0.0.1", officer)).hasMessageContaining("4 attempt(s) left");

        LoanOfferResponse signed = service.sign(issued.id(), code, true, "10.0.0.1", officer);

        assertThat(signed.status()).isEqualTo(OfferStatus.SIGNED);
        assertThat(signed.otpPhoneMasked()).isEqualTo("*********222");
        verify(loanOffers).accept(tenantId, applicationId);
        assertThat(service.isSigned(tenantId, applicationId)).isFalse(); // the repository mock answers existsBy... with false
        byte[] copy = service.document(issued.id(), true, officer);
        assertThat(LoanOfferService.sha256(copy)).isEqualTo(signed.signedSha256());
        try (PDDocument d = PDDocument.load(copy)) {
            assertThat(d.getNumberOfPages()).isGreaterThanOrEqualTo(2);
            assertThat(new PDFTextStripper().getText(d).replaceAll("\\s", "")).as("only the watermark is text").doesNotContain("JUMLA")
                    .contains("SIGNED" + issued.offerNo());
        }
        assertThatThrownBy(() -> service.sign(issued.id(), code, true, null, officer)).hasMessageContaining("is SIGNED");
    }

    @Test
    void aChangedStoredFileIsRefusedAndAReissueSupersedesTheUnsignedOffer() {
        language = "en";
        LoanOfferResponse first = service.issue(applicationId, null, officer);
        LoanOfferResponse second = service.issue(applicationId, "sw", officer);
        assertThat(offers.get(first.id()).getStatus()).isEqualTo(OfferStatus.SUPERSEDED);
        assertThat(second.language()).isEqualTo("sw");

        byte[] original = files.get(second.offerFileId());
        byte[] tampered = Arrays.copyOf(original, original.length + 1);
        files.put(second.offerFileId(), tampered);
        assertThat(service.verify(second.id(), officer).offerIntact()).isFalse();
        assertThatThrownBy(() -> service.document(second.id(), false, officer)).hasMessageContaining("no longer matches");

        service.decline(second.id(), "Will borrow later", officer);
        verify(loanOffers).decline(tenantId, applicationId, "Will borrow later");
    }

    @Test
    void englishKeyFactsDescribePenaltiesAndRepayment() throws Exception {
        language = "en";
        LoanOfferResponse o = service.issue(applicationId, null, officer);
        assertThat(o.keyFacts().penalties()).containsExactly("Instalment more than 5 days late: 2% of the overdue amount, once, at most TZS 5000 per instalment");
        assertThat(o.keyFacts().frequency()).isEqualTo("Monthly");
        assertThat(text(files.get(o.offerFileId()))).contains("TOTAL YOU WILL REPAY", "Annual percentage rate (APR)", "If you pay late");
    }

    private LoanOffers.Terms terms(LocalDate on) {
        VersionResponse v = new VersionResponse();
        v.setProductName("Biashara Loan");
        LoanTerms t = new LoanTerms();
        t.setInterestMethod(InterestMethod.DECLINING_EQUAL_INSTALMENT);
        v.setLoanTerms(t);
        ProductPenalty p = new ProductPenalty();
        p.setTriggerDpd(3);
        p.setGraceDays(2);
        p.setBasis(PenaltyBasis.PERCENT_OF_OVERDUE);
        p.setValue(new BigDecimal("2"));
        p.setFrequency(PenaltyFrequency.ONCE);
        p.setCap(new BigDecimal("5000"));
        v.setPenalties(List.of(p));
        v.setPrepaymentBehaviour(PrepaymentBehaviour.REDUCE_TENURE);
        ScheduleCalculator.Schedule s = ScheduleCalculator.calculate(new ScheduleCalculator.Input(new BigDecimal("1000000"), 6, RepaymentFrequency.MONTHLY,
                InterestMethod.DECLINING_EQUAL_INSTALMENT, new BigDecimal("24"), 365, 0, 0, on, List.of(), 2));
        return new LoanOffers.Terms(applicationId, "LA-1", customerId, UUID.randomUUID(), ApplicationStatus.APPROVED, on.plusDays(14), "TZS",
                new BigDecimal("1000000"), new BigDecimal("24"), 6, "Stock for the shop", v, s);
    }

    private static String text(byte[] pdf) throws Exception {
        try (PDDocument d = PDDocument.load(pdf)) {
            return new PDFTextStripper().getText(d);
        }
    }
}
