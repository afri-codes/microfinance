package tz.com.microfinace.payments.services;

import afriUtils.responses.AfriException;
import feign.FeignException;
import feign.Request;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.loans.dto.LoanTransactionResponse;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.payments.dto.*;
import tz.com.microfinace.payments.entities.*;
import tz.com.microfinace.payments.repositories.PaymentCollectionRepository;
import tz.com.microfinace.payments.repositories.ProcessedPaymentEventRepository;
import tz.com.microfinace.savings.dto.TransactionResponse;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CollectionServiceTest {
    private final UUID tenantId = UUID.randomUUID(), loanId = UUID.randomUUID(), accountId = UUID.randomUUID(), customerId = UUID.randomUUID();
    private final AuthContext officer = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, PaymentCollection> collections = new LinkedHashMap<>();
    private final Set<String> processed = new HashSet<>();
    private final List<PostingService.Posting> postings = new ArrayList<>();

    private final PaymentCollectionRepository repository = mock(PaymentCollectionRepository.class);
    private final ProcessedPaymentEventRepository processedRepository = mock(ProcessedPaymentEventRepository.class);
    private final PaymentServiceClient client = mock(PaymentServiceClient.class);
    private final LoanPortfolio loanPortfolio = mock(LoanPortfolio.class);
    private final LoanService loanService = mock(LoanService.class);
    private final SavingsDirectory savingsDirectory = mock(SavingsDirectory.class);
    private final SavingsService savingsService = mock(SavingsService.class);
    private final CustomerService customerService = mock(CustomerService.class);
    private final PostingService postingService = mock(PostingService.class);
    private final OrgUnitDirectory orgUnitDirectory = mock(OrgUnitDirectory.class);
    private CollectionService service;
    private PaymentResultListener listener;

    @BeforeEach
    void setUp() {
        PaymentRouter router = new PaymentRouter(loanPortfolio, loanService, savingsDirectory, savingsService, customerService, postingService, orgUnitDirectory);
        service = new CollectionService(repository, client, router, loanPortfolio, savingsDirectory, customerService, JsonMapper.builder().build(),
                "MICROFINANCE", "1140", "2410");
        listener = new PaymentResultListener(service, mock(MobilePayouts.class), processedRepository);
        when(repository.save(any())).thenAnswer(inv -> {
            PaymentCollection c = inv.getArgument(0);
            if (c.getId() == null) c.setId(UUID.randomUUID());
            collections.put(c.getId(), c);
            return c;
        });
        when(repository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(collections.get(inv.getArgument(0))));
        when(repository.findByReference(any())).thenAnswer(inv -> collections.values().stream().filter(c -> c.getReference().equals(inv.getArgument(0))).findFirst());
        when(processedRepository.existsById(any())).thenAnswer(inv -> processed.contains(inv.<String>getArgument(0)));
        when(processedRepository.save(any())).thenAnswer(inv -> { processed.add(inv.<ProcessedPaymentEvent>getArgument(0).getEventId()); return inv.getArgument(0); });
        when(loanPortfolio.loanIdByNumber(tenantId, "LN-1")).thenReturn(Optional.of(loanId));
        when(loanPortfolio.summary(tenantId, loanId)).thenReturn(Optional.of(new LoanPortfolio.LoanSummary(loanId, "LN-1", customerId, "TZS",
                new BigDecimal("925440.40"), LocalDate.now().plusDays(10), new BigDecimal("94559.60"))));
        when(savingsDirectory.accountIdByNumber(tenantId, "SA-1")).thenReturn(Optional.of(accountId));
        when(savingsDirectory.balance(tenantId, accountId)).thenReturn(Optional.of(new SavingsDirectory.AccountBalance(new BigDecimal("500000"), "TZS")));
        when(savingsDirectory.customerOf(tenantId, accountId)).thenReturn(customerId);
        when(customerService.getContact(eq(tenantId), any())).thenReturn(new CustomerContactView(customerId, "CU-1", "Mariam Said", "Mariam",
                "+255754111222", null, "sw", CustomerStatus.ACTIVE));
        when(orgUnitDirectory.headOffice(tenantId)).thenReturn(Optional.of(UUID.randomUUID()));
        when(postingService.post(any())).thenAnswer(inv -> { postings.add(inv.getArgument(0)); JournalResponse j = new JournalResponse(); j.setId(UUID.randomUUID()); return j; });
        when(loanService.repay(any(), any(), any(), any())).thenAnswer(inv -> { LoanTransactionResponse r = new LoanTransactionResponse(); r.setId(UUID.randomUUID()); return r; });
        when(savingsService.deposit(any(), any(), any(), any())).thenAnswer(inv -> { TransactionResponse r = new TransactionResponse(); r.setId(UUID.randomUUID()); return r; });
        when(client.create(any(), any())).thenAnswer(inv -> envelope("PROCESSING", inv.<RemotePaymentRequest>getArgument(1).getReference()));
    }

    @Test
    void startsAMobileMoneyPromptThroughPaymentService() {
        CollectionResponse c = service.start(new CollectionRequest("ln-1", new BigDecimal("94559.60"), null, null, null, null), officer);

        ArgumentCaptor<RemotePaymentRequest> sent = ArgumentCaptor.forClass(RemotePaymentRequest.class);
        verify(client).create(eq("clickpesa"), sent.capture());
        assertThat(sent.getValue().getSystem()).isEqualTo("MICROFINANCE");
        assertThat(sent.getValue().getReference()).isEqualTo(c.getReference()).startsWith("MF").hasSize(18);
        assertThat(sent.getValue().getMethod()).isEqualTo("MOBILE_MONEY");
        assertThat(sent.getValue().getPhoneNumber()).isEqualTo("+255754111222");
        assertThat(sent.getValue().getDescription()).isEqualTo("Loan repayment LN-1");
        assertThat(c.getStatus()).isEqualTo(CollectionStatus.PENDING);
        assertThat(c.getRemoteStatus()).isEqualTo("PROCESSING");
        assertThat(c.getPaymentReference()).isEqualTo("PAYTEST");
        assertThatThrownBy(() -> service.start(new CollectionRequest("LN-1", new BigDecimal("2000000"), null, null, null, null), officer))
                .hasMessageContaining("balance of 925440.40");
    }

    @Test
    void aRefusalFailsTheCollectionButATimeoutKeepsItPending() {
        doThrow(feign(400, "{\"error\":\"PAYMENT_GATEWAY_ERROR\",\"message\":\"M-Pesa payment method is not active\"}")).when(client).create(any(), any());
        CollectionResponse refused = service.start(new CollectionRequest("SA-1", new BigDecimal("5000"), null, null, null, null), officer);
        assertThat(refused.getStatus()).isEqualTo(CollectionStatus.FAILED);
        assertThat(refused.getMessage()).isEqualTo("M-Pesa payment method is not active");

        doThrow(feign(503, "")).when(client).create(any(), any());
        CollectionResponse retried = service.retry(refused.getId(), officer);
        assertThat(retried.getStatus()).isEqualTo(CollectionStatus.PENDING); // never assume failure: the prompt may be out
        assertThat(retried.getMessage()).contains("HTTP 503");
    }

    @Test
    void aSuccessIsPostedOnceAndRedeliveriesAreIgnored() {
        CollectionResponse c = service.start(new CollectionRequest("LN-1", new BigDecimal("94559.60"), null, null, null, null), officer);
        String event = result("e-1", c.getReference(), "SUCCESS", "94559.60");

        listener.onResult(event);
        listener.onResult(event);
        listener.onResult(result("e-2", c.getReference(), "SUCCESS", "94559.60")); // a second event for the same payment

        verify(loanService, times(1)).repay(eq(loanId), argThat(r -> "PAYTEST".equals(r.getExternalRef())), isNull(), any());
        assertThat(collections.get(c.getId()).getStatus()).isEqualTo(CollectionStatus.POSTED);
        assertThat(collections.get(c.getId()).getChannel()).isEqualTo("AIRTEL-MONEY");
        listener.onResult(result("e-3", "MF-OTHER", "SUCCESS", "1").replace("MICROFINANCE", "AFRITRANS"));
        verifyNoMoreInteractions(loanService);
    }

    @Test
    void aLateSuccessAfterAFailureIsStillPosted() {
        CollectionResponse c = service.start(new CollectionRequest("SA-1", new BigDecimal("20000"), null, null, null, null), officer);
        listener.onResult(result("e-1", c.getReference(), "FAILED", "20000"));
        assertThat(collections.get(c.getId()).getStatus()).isEqualTo(CollectionStatus.FAILED);

        listener.onResult(result("e-2", c.getReference(), "SUCCESS", "20000"));

        assertThat(collections.get(c.getId()).getStatus()).isEqualTo(CollectionStatus.POSTED);
        verify(savingsService).deposit(eq(accountId), any(), isNull(), any());
    }

    @Test
    void moneyTheAccountRefusesWaitsInSuspenseUntilRoutedOrRefunded() {
        CollectionResponse c = service.start(new CollectionRequest("LN-1", new BigDecimal("50000"), null, null, null, null), officer);
        when(loanService.repay(any(), any(), any(), any())).thenThrow(new AfriException("LN-1 is CLOSED"));

        listener.onResult(result("e-1", c.getReference(), "SUCCESS", "50000"));

        PaymentCollection held = collections.get(c.getId());
        assertThat(held.getStatus()).isEqualTo(CollectionStatus.NEEDS_ATTENTION);
        assertThat(held.getMessage()).contains("LN-1 is CLOSED");
        assertThat(postings.get(0).lines()).extracting(PostingService.Line::accountCode).containsExactly("1140", "2410");

        CollectionResponse routed = service.resolve(c.getId(), new ResolveRequest("SA-1", "Loan already settled; saved instead"), officer);
        assertThat(routed.getStatus()).isEqualTo(CollectionStatus.RESOLVED);
        verify(savingsService).deposit(eq(accountId), argThat(r -> r.getAmount().compareTo(new BigDecimal("50000")) == 0), isNull(), any());
        assertThat(postings.get(1).lines().get(1).debit()).isEqualByComparingTo("50000"); // suspense cleared
        assertThatThrownBy(() -> service.refund(c.getId(), "x", officer)).hasMessageContaining("not waiting in suspense");
    }

    private RemoteEnvelope envelope(String status, String reference) {
        return new RemoteEnvelope("SUCCESS", 5001, "Payment created successfully", new RemotePayment(true, status, "CLICKPESA", "MOBILE_MONEY", "MICROFINANCE",
                reference, "PAYTEST", 1, new BigDecimal("94559.60"), "TZS", "255754111222", null, null, null, null, null, null));
    }

    private static String result(String eventId, String reference, String status, String amount) {
        return "{\"eventId\":\"" + eventId + "\",\"system\":\"MICROFINANCE\",\"reference\":\"" + reference + "\",\"attempt\":1,\"paymentReference\":\"PAYTEST\","
                + "\"status\":\"" + status + "\",\"amount\":" + amount + ",\"currency\":\"TZS\",\"provider\":\"CLICKPESA\",\"transactionId\":\"LCP123\","
                + "\"channel\":\"AIRTEL-MONEY\",\"method\":\"MOBILE_MONEY\",\"paidAt\":\"2026-11-14T10:00:00\",\"failureReason\":null,\"newField\":1}";
    }

    private static FeignException feign(int status, String body) {
        Request request = Request.create(Request.HttpMethod.POST, "http://payment-service/api/v2/payments/clickpesa", Map.of(), null, StandardCharsets.UTF_8, null);
        return FeignException.errorStatus("create", feign.Response.builder().status(status).reason("x").request(request)
                .headers(Map.of()).body(body, StandardCharsets.UTF_8).build());
    }
}
