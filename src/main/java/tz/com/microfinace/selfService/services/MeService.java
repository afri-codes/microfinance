package tz.com.microfinace.selfService.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.dto.DeliveryRequest;
import tz.com.microfinace.documentGeneration.dto.LoanOfferResponse;
import tz.com.microfinace.documentGeneration.entities.DeliveryChannel;
import tz.com.microfinace.documentGeneration.entities.OfferStatus;
import tz.com.microfinace.documentGeneration.services.LoanOfferService;
import tz.com.microfinace.documentGeneration.services.OfferPdf;
import tz.com.microfinace.kyc.dto.KycDocumentRequest;
import tz.com.microfinace.kyc.services.KycService;
import tz.com.microfinace.loans.dto.ApplicationRequest;
import tz.com.microfinace.loans.dto.ApplicationResponse;
import tz.com.microfinace.loans.dto.LoanResponse;
import tz.com.microfinace.loans.entities.TopUpOffer;
import tz.com.microfinace.loans.services.*;
import tz.com.microfinace.notification.entities.NotificationPreference;
import tz.com.microfinace.notification.repositories.NotificationPreferenceRepository;
import tz.com.microfinace.payments.dto.CollectionRequest;
import tz.com.microfinace.payments.dto.CollectionResponse;
import tz.com.microfinace.payments.services.CollectionService;
import tz.com.microfinace.privacy.dto.ConsentDtos;
import tz.com.microfinace.privacy.dto.DsrDtos;
import tz.com.microfinace.privacy.entities.ConsentChannel;
import tz.com.microfinace.privacy.entities.DsrType;
import tz.com.microfinace.privacy.services.ConsentService;
import tz.com.microfinace.privacy.services.DsrService;
import tz.com.microfinace.savings.dto.StatementResponse;
import tz.com.microfinace.savings.dto.TransactionResponse;
import tz.com.microfinace.savings.entities.Direction;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;
import tz.com.microfinace.selfService.entities.Complaint;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.entities.SelfServicePayment;
import tz.com.microfinace.selfService.repositories.ComplaintRepository;
import tz.com.microfinace.selfService.repositories.SelfServicePaymentRepository;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The customer's own view and actions in the app and portal (BP-42, FR-CHN-01..05, API spec section 3). Every call
 * resolves the signed-in customer from the session and refuses anything that is not theirs. Actions the institution
 * performs on the customer's behalf (drafting an application, issuing the offer) run as the customer's loan officer,
 * and the application is marked SELF_SERVICE.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MeService {
    private static final int COMPLAINT_DAYS = 10;

    private final CustomerAuthService auth;
    private final CustomerService customerService;
    private final LoanPortfolio loanPortfolio;
    private final LoanService loanService;
    private final LoanApplicationService applicationService;
    private final TopUpService topUpService;
    private final TopUpCampaignService campaignService;
    private final CoolingOffService coolingOffService;
    private final LoanOfferService offerService;
    private final SavingsDirectory savingsDirectory;
    private final SavingsService savingsService;
    private final CollectionService collectionService;
    private final SelfServicePaymentRepository paymentRepository;
    private final ComplaintRepository complaintRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final ConsentService consentService;
    private final DsrService dsrService;
    private final FileService fileService;
    private final KycService kycService;
    private final tz.com.microfinace.notification.repositories.CustomerDeviceRepository deviceRepository;
    private final tz.com.microfinace.support.services.FaqAssistant faqAssistant;
    private final TenantService tenantService;

    public record Me(UUID customerId, String customerNo, String name, String phone, String language, boolean reminders) {
    }

    public record Accounts(List<LoanPortfolio.LoanSummary> loans, List<SavingsDirectory.AccountSummary> savings) {
    }

    public record PayRequest(UUID loanId, UUID accountId, BigDecimal amount, String phone) {
    }

    public record LoanRequest(UUID topUpOfLoanId, UUID productId, BigDecimal amount, Integer tenure, String purpose, BigDecimal monthlyIncome,
                              BigDecimal monthlyExpenses) {
    }

    public record KeyFacts(UUID applicationId, UUID offerId, String offerNo, String status, String script) {
    }

    public record ComplaintRequest(String category, String text) {
    }

    // ---------------------------------------------------------------- profile

    @Transactional(readOnly = true)
    public Me me(AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        CustomerContactView v = customerService.getContact(c.getTenantId(), c.getCustomerId());
        NotificationPreference p = preferenceRepository.findByTenantIdAndCustomerId(c.getTenantId(), c.getCustomerId()).orElse(null);
        return new Me(c.getCustomerId(), v.customerNo(), v.displayName(), CustomerAuthService.mask(v.phone()),
                p != null && p.getLanguage() != null ? p.getLanguage() : v.preferredLanguage(), p == null || p.isReminders());
    }

    @Transactional
    public Me preferences(String language, Boolean reminders, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        if (language != null && !language.matches("en|sw")) throw new AfriException("Languages are en and sw", ResponseEnum.VALIDATION_ERROR);
        NotificationPreference p = preferenceRepository.findByTenantIdAndCustomerId(c.getTenantId(), c.getCustomerId()).orElseGet(() -> {
            NotificationPreference n = new NotificationPreference();
            n.setTenantId(c.getTenantId());
            n.setCustomerId(c.getCustomerId());
            n.setReminders(true);
            return n;
        });
        if (language != null) p.setLanguage(language);
        if (reminders != null) p.setReminders(reminders);
        preferenceRepository.save(p);
        return me(ctx);
    }

    // ---------------------------------------------------------------- view (FR-CHN-01)

    @Transactional(readOnly = true)
    public Accounts accounts(AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        return new Accounts(loanPortfolio.activeSummaries(c.getTenantId(), Set.of(c.getCustomerId())),
                savingsDirectory.openAccountsOfCustomers(c.getTenantId(), Set.of(c.getCustomerId())));
    }

    @Transactional(readOnly = true)
    public LoanResponse loan(UUID loanId, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        LoanResponse l = loanService.get(loanId, ctx);
        if (!c.getCustomerId().equals(l.getCustomerId())) throw notYours();
        return l;
    }

    @Transactional(readOnly = true)
    public StatementResponse statement(UUID accountId, LocalDate from, LocalDate to, AuthContext ctx) {
        own(accountId, ctx);
        LocalDate t = to == null ? LocalDate.now() : to, f = from == null ? t.minusMonths(1) : from;
        if (f.isBefore(t.minusYears(1))) throw new AfriException("A statement covers at most a year", ResponseEnum.VALIDATION_ERROR);
        return savingsService.statement(accountId, f, t, ctx);
    }

    @Transactional(readOnly = true)
    public byte[] statementPdf(UUID accountId, LocalDate from, LocalDate to, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        StatementResponse s = statement(accountId, from, to, ctx);
        CustomerContactView v = customerService.getContact(c.getTenantId(), c.getCustomerId());
        List<OfferPdf.StatementRow> rows = new ArrayList<>();
        for (TransactionResponse t : s.getTransactions()) {
            boolean debit = t.getDirection() == Direction.DEBIT;
            rows.add(new OfferPdf.StatementRow(t.getBusinessDate(), t.getTransactionNo(), t.getType() + " " + t.getChannel(), debit ? t.getAmount() : null,
                    debit ? null : t.getAmount(), t.getBalanceAfter()));
        }
        return OfferPdf.statement(tenantService.getTenant(c.getTenantId()).getLegalName(), v.displayName(), v.customerNo(), s.getAccountNo(), s.getCurrency(),
                s.getFrom(), s.getTo(), s.getOpeningBalance(), rows, s.getClosingBalance(), "sw".equals(me(ctx).language()));
    }

    // ---------------------------------------------------------------- pay (FR-CHN-02)

    /** An STK push to the customer's phone for a repayment or deposit; the same key gives the same payment. */
    @Transactional
    public CollectionResponse pay(PayRequest r, String idempotencyKey, String channel, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        if (idempotencyKey == null || idempotencyKey.isBlank()) throw new AfriException("Send an Idempotency-Key with the payment", ResponseEnum.VALIDATION_ERROR);
        Optional<SelfServicePayment> again = paymentRepository.findByTenantIdAndIdempotencyKey(c.getTenantId(), idempotencyKey.trim());
        if (again.isPresent()) {
            if (!again.get().getCustomerId().equals(c.getCustomerId())) throw notYours();
            return collectionService.get(again.get().getCollectionId(), ctx);
        }
        if (r == null || r.amount() == null || r.amount().signum() <= 0 || (r.loanId() == null) == (r.accountId() == null)) {
            throw new AfriException("Give the amount and either the loan or the savings account", ResponseEnum.VALIDATION_ERROR);
        }
        String reference;
        if (r.loanId() != null) {
            LoanPortfolio.LoanSummary s = loanPortfolio.summary(c.getTenantId(), r.loanId()).filter(x -> x.customerId().equals(c.getCustomerId())).orElseThrow(this::notYours);
            reference = s.loanNo();
        } else {
            reference = savingsService.getAccount(own(r.accountId(), ctx), ctx).getAccountNo();
        }
        CollectionRequest req = new CollectionRequest();
        req.setReference(reference);
        req.setAmount(r.amount());
        req.setPhone(r.phone());
        CollectionResponse out = collectionService.start(req, ctx);
        SelfServicePayment p = new SelfServicePayment();
        p.setTenantId(c.getTenantId());
        p.setCustomerId(c.getCustomerId());
        p.setIdempotencyKey(idempotencyKey.trim());
        p.setCollectionId(out.getId());
        p.setChannel(channel);
        paymentRepository.save(p);
        return out;
    }

    public CollectionResponse payment(UUID collectionId, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        paymentRepository.findByTenantIdAndCollectionId(c.getTenantId(), collectionId).filter(p -> p.getCustomerId().equals(c.getCustomerId())).orElseThrow(this::notYours);
        return collectionService.refresh(collectionId, ctx);
    }

    // ---------------------------------------------------------------- apply and top-up (FR-CHN-03)

    @Transactional(readOnly = true)
    public List<TopUpOffer> offers(AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        return campaignService.openOffersOf(c.getTenantId(), c.getCustomerId());
    }

    /**
     * A loan request from the app: drafted on the customer's behalf by their loan officer's desk, marked
     * SELF_SERVICE and submitted at once, so scoring decides; only the automatic bands move on without an officer.
     */
    /**
     * Not one transaction: the draft is kept even when submission is refused (a guarantor or document missing, or a
     * limit), so the request reaches the officer with its open checks instead of disappearing (BP-42).
     */
    public ApplicationResponse requestLoan(LoanRequest r, String channel, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        AuthContext desk = desk(c);
        if (r == null || r.amount() == null || r.tenure() == null) throw new AfriException("Give the amount and the number of instalments", ResponseEnum.VALIDATION_ERROR);
        CustomerProductView me = customerService.getForProducts(c.getTenantId(), c.getCustomerId());
        ApplicationResponse a;
        if (r.topUpOfLoanId() != null) {
            LoanPortfolio.LoanSummary s = loanPortfolio.summary(c.getTenantId(), r.topUpOfLoanId()).filter(x -> x.customerId().equals(c.getCustomerId())).orElseThrow(this::notYours);
            UUID product = r.productId();
            if (product == null) product = loanService.get(s.loanId(), ctx).getProductId();
            a = topUpService.create(s.loanId(), request(c, me, product, r), desk);
        } else {
            if (r.productId() == null) throw new AfriException("Choose the product", ResponseEnum.VALIDATION_ERROR);
            a = applicationService.create(request(c, me, r.productId(), r), desk);
        }
        applicationService.markChannel(a.getId(), channel, desk);
        try {
            a = applicationService.submit(a.getId(), desk);
        } catch (AfriException e) {
            ApplicationResponse draft = applicationService.get(a.getId(), desk);
            draft.setDecisionComment("Waiting for your loan officer: " + e.getMessage());
            log.info("Self-service loan request {} by customer {} kept for the officer: {}", draft.getApplicationNo(), c.getCustomerId(), e.getMessage());
            return draft;
        }
        log.info("Self-service loan request {} by customer {}: {}", a.getApplicationNo(), c.getCustomerId(), a.getStatus());
        return a;
    }

    private static ApplicationRequest request(CustomerCredential c, CustomerProductView me, UUID productId, LoanRequest r) {
        return new ApplicationRequest(c.getCustomerId(), productId, me.branchId(), r.amount(), r.tenure(), tz.com.microfinace.product.entities.RepaymentFrequency.MONTHLY, null,
                r.purpose() == null ? "Requested in the app" : r.purpose(), r.monthlyIncome(), r.monthlyExpenses(), BigDecimal.ZERO, List.of(), List.of(), List.of());
    }

    @Transactional(readOnly = true)
    public List<ApplicationResponse> loanRequests(AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        return applicationService.search(null, c.getCustomerId(), null, PageRequest.of(0, 20), ctx).getContent();
    }

    /** The key facts of an approved request (BP-21, BP-64): the offer is issued if needed and its delivery in the app recorded. */
    @Transactional
    public KeyFacts keyFacts(UUID applicationId, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        ownApplication(applicationId, ctx);
        AuthContext desk = desk(c);
        LoanOfferResponse offer = currentOffer(applicationId, desk).orElseGet(() -> offerService.issue(applicationId, me(ctx).language(), desk));
        if (offerService.deliveries(offer.id(), desk).stream().noneMatch(d -> d.getChannel() == DeliveryChannel.APP)) {
            offerService.deliver(offer.id(), new DeliveryRequest(DeliveryChannel.APP, offer.language(), null, "Read in the customer app"), desk);
        }
        return new KeyFacts(applicationId, offer.id(), offer.offerNo(), offer.status().name(), offerService.script(offer.id(), desk));
    }

    @Transactional
    public LoanOfferResponse sendSigningCode(UUID applicationId, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        ownApplication(applicationId, ctx);
        LoanOfferResponse offer = currentOffer(applicationId, desk(c)).orElseThrow(() -> new AfriException("Read the key facts first", ResponseEnum.VALIDATION_ERROR));
        return offerService.sendCode(offer.id(), desk(c));
    }

    /** Signs the offer with the code sent to the customer's phone; this accepts the loan (BP-21). */
    @Transactional(noRollbackFor = AfriException.class)
    public LoanOfferResponse accept(UUID applicationId, String code, String ip, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        ownApplication(applicationId, ctx);
        LoanOfferResponse offer = currentOffer(applicationId, desk(c)).orElseThrow(() -> new AfriException("Read the key facts first", ResponseEnum.VALIDATION_ERROR));
        return offerService.sign(offer.id(), code, true, ip, desk(c));
    }

    public byte[] offerPdf(UUID applicationId, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        ownApplication(applicationId, ctx);
        LoanOfferResponse offer = currentOffer(applicationId, desk(c)).orElseThrow(() -> new AfriException("No offer yet", ResponseEnum.VALIDATION_ERROR));
        return offerService.document(offer.id(), offer.status() == OfferStatus.SIGNED, desk(c));
    }

    @Transactional(readOnly = true)
    public CoolingOffService.Quote coolingOff(UUID loanId, AuthContext ctx) {
        loan(loanId, ctx);
        return coolingOffService.quote(loanId, ctx);
    }

    // ---------------------------------------------------------------- guarantors (FR-CHN-04)

    public record Guarantees(List<LoanApplicationService.GuaranteeRequest> requests, BigDecimal exposure, BigDecimal limit) {
    }

    @Transactional(readOnly = true)
    public Guarantees guarantees(AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        return new Guarantees(applicationService.guaranteeRequestsFor(c.getTenantId(), c.getCustomerId()), applicationService.guaranteeExposure(c.getTenantId(), c.getCustomerId()),
                exposureLimit(c));
    }

    /** Accepting needs the PIN and must stay within the exposure limit: three times the guarantor's savings. */
    @Transactional(noRollbackFor = AfriException.class)
    public Guarantees decideGuarantee(UUID applicationId, boolean accept, String pin, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        auth.checkPin(c, pin);
        if (accept) {
            LoanApplicationService.GuaranteeRequest g = applicationService.guaranteeRequestsFor(c.getTenantId(), c.getCustomerId()).stream()
                    .filter(x -> x.applicationId().equals(applicationId)).findFirst().orElseThrow(this::notYours);
            BigDecimal after = applicationService.guaranteeExposure(c.getTenantId(), c.getCustomerId()).add(g.guaranteedAmount() == null ? BigDecimal.ZERO : g.guaranteedAmount());
            BigDecimal limit = exposureLimit(c);
            if (after.compareTo(limit) > 0) {
                throw new AfriException("Guaranteeing " + g.guaranteedAmount().toPlainString() + " would take what you guarantee to " + after.toPlainString()
                        + ", above " + limit.toPlainString() + " (three times your savings)", ResponseEnum.VALIDATION_ERROR);
            }
        }
        applicationService.guarantorDecision(c.getTenantId(), applicationId, c.getCustomerId(), accept);
        return guarantees(ctx);
    }

    private BigDecimal exposureLimit(CustomerCredential c) {
        String ccy = tenantService.getSettings(c.getTenantId()).getBaseCurrency();
        return savingsDirectory.totalBalance(c.getTenantId(), c.getCustomerId(), ccy).multiply(BigDecimal.valueOf(3));
    }

    // ---------------------------------------------------------------- documents, complaints, privacy, consents

    /** A document photo for the KYC queue (BP-42 upload documents; the file service checks type and size). */
    @Transactional
    public Upload uploadDocument(DocumentType type, String base64, String documentNumber, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        if (type == null || base64 == null || base64.isBlank()) throw new AfriException("Give the document type and the file", ResponseEnum.VALIDATION_ERROR);
        AuthContext desk = desk(c);
        Upload u = fileService.uploadFileBase64(base64, "Uploaded by the customer in the app", type, desk);
        kycService.addDocument(c.getCustomerId(), new KycDocumentRequest(type, u.getId(), documentNumber, null, null), desk);
        return u;
    }

    @Transactional
    public Complaint complain(ComplaintRequest r, String channel, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        if (r == null || r.text() == null || r.text().isBlank()) throw new AfriException("Describe the problem", ResponseEnum.VALIDATION_ERROR);
        Complaint x = new Complaint();
        x.setTenantId(c.getTenantId());
        x.setComplaintNo(DocumentNumbers.next("CP", no -> complaintRepository.existsByTenantIdAndComplaintNo(c.getTenantId(), no)));
        x.setCustomerId(c.getCustomerId());
        x.setChannel(channel);
        x.setCategory(r.category() == null || r.category().isBlank() ? "GENERAL" : r.category().trim().toUpperCase(Locale.ROOT));
        x.setText(r.text().trim());
        x.setDueAt(LocalDateTime.now().plusDays(COMPLAINT_DAYS));
        x.setCreatedBy(ctx.userId());
        return complaintRepository.save(x);
    }

    @Transactional(readOnly = true)
    public List<Complaint> complaints(AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        return complaintRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(c.getTenantId(), c.getCustomerId());
    }

    @Transactional
    public DsrDtos.DsrView privacyRequest(DsrType type, String details, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        return dsrService.create(new DsrDtos.CreateRequest(c.getCustomerId(), type, ConsentChannel.MOBILE_APP, details), desk(c));
    }

    /** The consent dashboard (FR-CHN-05): what the customer agreed to, and withdrawing it. */
    @Transactional(readOnly = true)
    public Object consents(AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        return consentService.states(c.getCustomerId(), desk(c));
    }

    @Transactional
    public Object withdrawConsent(String purpose, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        return consentService.record(c.getCustomerId(), new ConsentDtos.ConsentRequest(purpose, ConsentDtos.Decision.WITHDRAW, ConsentChannel.MOBILE_APP,
                "Withdrawn in the customer app", me(ctx).language()), desk(c));
    }

    // ---------------------------------------------------------------- helpers

    /** The customer's loan officer, for what the institution does on the customer's behalf. */
    AuthContext desk(CustomerCredential c) {
        UUID officer = customerService.getForProducts(c.getTenantId(), c.getCustomerId()).officerId();
        if (officer == null) throw new AfriException("Your branch has not yet assigned you a loan officer; please visit the branch", ResponseEnum.VALIDATION_ERROR);
        return new AuthContext(officer, c.getTenantId(), null, "ADMIN");
    }

    private UUID own(UUID accountId, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        if (accountId == null || !c.getCustomerId().equals(savingsDirectory.customerOf(c.getTenantId(), accountId))) throw notYours();
        return accountId;
    }

    private void ownApplication(UUID applicationId, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        if (!c.getCustomerId().equals(applicationService.get(applicationId, ctx).getCustomerId())) throw notYours();
    }

    private Optional<LoanOfferResponse> currentOffer(UUID applicationId, AuthContext desk) {
        return offerService.forApplication(applicationId, desk).stream().filter(o -> o.status() != OfferStatus.SUPERSEDED && o.status() != OfferStatus.DECLINED
                && o.status() != OfferStatus.EXPIRED).findFirst();
    }

    private AfriException notYours() {
        return new AfriException("Not found", ResponseEnum.NOT_FOUND);
    }

    // ---------------------------------------------------------------- devices (BP-42 device management, BP-44 push)

    public record DeviceRequest(String pushToken, String platform, String model) {
    }

    /** The app registers (or refreshes) this phone's push token; a token moved from another customer is taken over. */
    @Transactional
    public tz.com.microfinace.notification.entities.CustomerDevice registerDevice(DeviceRequest r, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        if (r == null || r.pushToken() == null || r.pushToken().isBlank() || r.pushToken().length() > 500) {
            throw new AfriException("Give the device's push token", ResponseEnum.VALIDATION_ERROR);
        }
        tz.com.microfinace.notification.entities.CustomerDevice d = deviceRepository.findByPushToken(r.pushToken().trim())
                .orElseGet(tz.com.microfinace.notification.entities.CustomerDevice::new);
        d.setTenantId(c.getTenantId());
        d.setCustomerId(c.getCustomerId());
        d.setPushToken(r.pushToken().trim());
        d.setPlatform(r.platform());
        d.setModel(r.model());
        d.setActive(true);
        d.setLastSeenAt(java.time.LocalDateTime.now());
        return deviceRepository.save(d);
    }

    @Transactional(readOnly = true)
    public List<tz.com.microfinace.notification.entities.CustomerDevice> devices(AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        return deviceRepository.findByTenantIdAndCustomerIdOrderByLastSeenAtDesc(c.getTenantId(), c.getCustomerId());
    }

    /** A lost or old phone stops receiving notifications. */
    @Transactional
    public tz.com.microfinace.notification.entities.CustomerDevice removeDevice(UUID deviceId, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        tz.com.microfinace.notification.entities.CustomerDevice d = deviceRepository.findById(deviceId)
                .filter(x -> x.getCustomerId().equals(c.getCustomerId()) && x.getTenantId().equals(c.getTenantId())).orElseThrow(this::notYours);
        d.setActive(false);
        return deviceRepository.save(d);
    }

    // ---------------------------------------------------------------- help (BP-42 FAQ assistant, escalation to a person)

    @Transactional
    public tz.com.microfinace.support.services.FaqAssistant.Answer ask(String question, AuthContext ctx) {
        CustomerCredential c = auth.credentialOf(ctx.userId());
        String language = customerService.getContact(c.getTenantId(), c.getCustomerId()).preferredLanguage();
        return faqAssistant.ask(c.getTenantId(), question, language == null || language.isBlank() ? "sw" : language);
    }

    @Transactional
    public void helpful(UUID articleId, AuthContext ctx) {
        faqAssistant.helpful(auth.credentialOf(ctx.userId()).getTenantId(), articleId);
    }

    /** The answers did not help: a service request for a person, with the question (BP-43 takes it from there). */
    @Transactional
    public Complaint askPerson(String question, String channel, AuthContext ctx) {
        return complain(new ComplaintRequest("QUESTION", question), channel, ctx);
    }
}
