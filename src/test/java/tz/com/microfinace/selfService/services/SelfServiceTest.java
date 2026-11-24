package tz.com.microfinace.selfService.services;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import tz.com.microfinace.auth.dto.LoginResponse;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.AuthenticationService;
import tz.com.microfinace.auth.services.SecureTokens;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.channelGateway.entities.UssdServiceCode;
import tz.com.microfinace.channelGateway.entities.UssdSession;
import tz.com.microfinace.channelGateway.repositories.UssdServiceCodeRepository;
import tz.com.microfinace.channelGateway.repositories.UssdSessionRepository;
import tz.com.microfinace.channelGateway.services.UssdService;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.entities.CustomerOtp;
import tz.com.microfinace.selfService.repositories.CustomerCredentialRepository;
import tz.com.microfinace.selfService.repositories.CustomerOtpRepository;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SelfServiceTest {
    final UUID tenantId = UUID.randomUUID(), customer = UUID.randomUUID(), userId = UUID.randomUUID(), loanId = UUID.randomUUID();
    final Map<UUID, CustomerCredential> creds = new LinkedHashMap<>();
    final Map<UUID, CustomerOtp> otps = new LinkedHashMap<>();
    final Map<UUID, UssdSession> sessions = new LinkedHashMap<>();
    final List<String> smsSent = new ArrayList<>();

    final CustomerCredentialRepository credRepo = mock(CustomerCredentialRepository.class);
    final CustomerOtpRepository otpRepo = mock(CustomerOtpRepository.class);
    final CustomerService customers = mock(CustomerService.class);
    final TenantService tenants = mock(TenantService.class);
    final UserService users = mock(UserService.class);
    final AuthenticationService authentication = mock(AuthenticationService.class);
    final OfferSms sms = mock(OfferSms.class);
    final CustomerAuthService auth = new CustomerAuthService(credRepo, otpRepo, customers, tenants, users, authentication, new BCryptPasswordEncoder(4), sms);

    SelfServiceTest() {
        stub(credRepo, creds);
        when(credRepo.findByTenantIdAndCustomerId(eq(tenantId), any())).thenAnswer(i -> creds.values().stream().filter(c -> c.getCustomerId().equals(i.getArgument(1))).findFirst());
        when(credRepo.findByUserId(any())).thenAnswer(i -> creds.values().stream().filter(c -> c.getUserId().equals(i.getArgument(0))).findFirst());
        stub(otpRepo, otps);
        when(otpRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(otps.get(i.getArgument(0))));
        when(tenants.activeIdByCode("UPENDO")).thenReturn(Optional.of(tenantId));
        TenantResponse t = new TenantResponse();
        t.setLegalName("Upendo SACCOS");
        when(tenants.getTenant(tenantId)).thenReturn(t);
        when(customers.activeIdByPhone(tenantId, "+255754000111")).thenReturn(Optional.of(customer));
        when(customers.getContact(tenantId, customer)).thenReturn(new CustomerContactView(customer, "CU-1", "Asha Juma", "Asha", "+255754000111", null, "en", CustomerStatus.ACTIVE));
        when(customers.idNumberMatches(tenantId, customer, "19900101-12345")).thenReturn(true);
        when(users.ensureCustomerUser(eq(tenantId), eq(customer), any(), any())).thenReturn(userId);
        when(authentication.signInCustomer(userId)).thenAnswer(i -> LoginResponse.builder().accessToken("token").userType("CUSTOMER").build());
        when(sms.configured()).thenReturn(true);
        doAnswer(i -> smsSent.add(i.getArgument(1))).when(sms).send(any(), any());
    }

    private String lastCode() {
        Matcher m = Pattern.compile("(\\d{6})").matcher(smsSent.get(smsSent.size() - 1));
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private LoginResponse signIn(String pin) {
        var c = auth.start(new CustomerAuthService.StartRequest("UPENDO", "+255754000111", null));
        return auth.verify(new CustomerAuthService.VerifyRequest("UPENDO", c.challengeId(), lastCode(), pin, null));
    }

    @Test
    void aCustomerSignsInWithPhoneCodeAndPinAndFiveWrongPinsLockIt() {
        var unknown = auth.start(new CustomerAuthService.StartRequest("UPENDO", "+255700000000", null));
        assertThat(unknown.challengeId()).as("same answer for an unknown number").isNotNull();
        assertThat(smsSent).isEmpty();
        assertThatThrownBy(() -> auth.verify(new CustomerAuthService.VerifyRequest("UPENDO", unknown.challengeId(), "123456", "4826", null))).hasMessageContaining("not right");

        var c = auth.start(new CustomerAuthService.StartRequest("UPENDO", "+255754000111", null));
        assertThat(c.sentTo()).isEqualTo("*********111");
        assertThatThrownBy(() -> auth.verify(new CustomerAuthService.VerifyRequest("UPENDO", c.challengeId(), lastCode(), "1111", null))).hasMessageContaining("repeated or running");
        assertThatThrownBy(() -> auth.verify(new CustomerAuthService.VerifyRequest("UPENDO", c.challengeId(), lastCode(), "0111", null))).hasMessageContaining("end of your phone");
        assertThat(auth.verify(new CustomerAuthService.VerifyRequest("UPENDO", c.challengeId(), lastCode(), "4826", null)).getAccessToken()).isEqualTo("token");
        CustomerCredential cred = creds.values().iterator().next();
        assertThat(cred.getPinHash()).isNotEqualTo("4826").startsWith("$2");
        assertThatThrownBy(() -> auth.verify(new CustomerAuthService.VerifyRequest("UPENDO", c.challengeId(), lastCode(), "4826", null))).hasMessageContaining("expired");

        for (int k = 1; k <= 4; k++) assertThatThrownBy(() -> signIn("9999")).hasMessageContaining("Wrong PIN");
        assertThatThrownBy(() -> signIn("9999")).hasMessageContaining("now locked");
        assertThat(cred.getStatus()).isEqualTo(CustomerCredential.Status.LOCKED);
        assertThatThrownBy(() -> signIn("4826")).hasMessageContaining("locked");

        var reset = auth.start(new CustomerAuthService.StartRequest("UPENDO", "+255754000111", CustomerOtp.Purpose.PIN_RESET));
        String code = lastCode();
        assertThatThrownBy(() -> auth.verify(new CustomerAuthService.VerifyRequest("UPENDO", reset.challengeId(), code, "5937", "1234"))).hasMessageContaining("ID number does not match");
        auth.verify(new CustomerAuthService.VerifyRequest("UPENDO", reset.challengeId(), code, "5937", "19900101-12345"));
        assertThat(cred.getStatus()).isEqualTo(CustomerCredential.Status.ACTIVE);
        assertThat(signIn("5937").getAccessToken()).isEqualTo("token");
    }

    @Test
    void ussdWalksLanguagePinAndMenusWithinTheScreenLimitAndPaysOncePerSession() {
        signIn("4826");
        UssdServiceCodeRepository codeRepo = mock(UssdServiceCodeRepository.class);
        UssdServiceCode code = new UssdServiceCode();
        code.setServiceCode("*150*12#");
        code.setTenantId(tenantId);
        code.setKeyHash(SecureTokens.hash("aggregator-key-0123456789"));
        when(codeRepo.findByServiceCode("*150*12#")).thenReturn(Optional.of(code));
        UssdSessionRepository sessionRepo = mock(UssdSessionRepository.class);
        stub(sessionRepo, sessions);
        when(sessionRepo.findByTenantIdAndSessionId(eq(tenantId), any())).thenAnswer(i -> sessions.values().stream().filter(s -> s.getSessionId().equals(i.getArgument(1))).findFirst());
        MeService me = mock(MeService.class);
        when(me.accounts(any())).thenReturn(new MeService.Accounts(List.of(new LoanPortfolio.LoanSummary(loanId, "LN-261114-ABC", customer, "TZS", new BigDecimal("450000"),
                LocalDate.now().plusDays(10), new BigDecimal("75000"))), List.of(new SavingsDirectory.AccountSummary(UUID.randomUUID(), "SA-261114-XYZ9", customer, "TZS",
                new BigDecimal("120000")))));
        UssdService ussd = new UssdService(codeRepo, sessionRepo, credRepo, auth, me, customers, mock(LoanPortfolio.class), mock(SavingsDirectory.class), tenants, sms);
        java.util.function.BiFunction<String, String, String> dial = (session, text) -> ussd.handle(new UssdService.Request(session, "+255754000111", "*150*12#", text),
                "aggregator-key-0123456789");

        assertThatThrownBy(() -> ussd.handle(new UssdService.Request("s0", "+255754000111", "*150*12#", ""), "wrong")).hasMessageContaining("Unknown short code or key");
        assertThat(dial.apply("s1", "")).startsWith("CON Karibu Upendo SACCOS");
        assertThat(dial.apply("s1", "2")).isEqualTo("CON Enter your PIN:");
        assertThat(dial.apply("s1", "2*4826")).startsWith("CON 1 Balances");
        assertThat(dial.apply("s1", "2*4826*1")).startsWith("END Savings ...XYZ9: TZS 120,000").contains("Loan LN-261114-ABC: TZS 450,000");
        assertThat(dial.apply("s2", "1*4826*3")).startsWith("CON Chagua:\n1 LN-261114-ABC");
        assertThat(dial.apply("s2", "1*4826*3*1")).contains("rejesho 75,000");
        assertThat(dial.apply("s2", "1*4826*3*1*75000")).contains("Lipa TZS 75,000 kwa LN-261114-ABC?");
        assertThat(dial.apply("s2", "1*4826*3*1*75000*1")).startsWith("END Utapokea ombi la kulipa");
        verify(me).pay(argThat(p -> p.loanId().equals(loanId) && p.amount().compareTo(new BigDecimal("75000")) == 0), eq("USSD:s2"), eq("USSD"), any());
        assertThat(dial.apply("s3", "2*0000")).startsWith("END Wrong PIN; 4 tries left");
        assertThat(sessions.values()).allSatisfy(s -> assertThat(s.getMsisdnMasked()).doesNotContain("754000"));
        assertThat(UssdServiceTestHelper.fit("CON " + "x".repeat(300))).hasSize(182);
    }

    @SuppressWarnings("unchecked")
    static <T extends BaseEntity<UUID>> void stub(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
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
