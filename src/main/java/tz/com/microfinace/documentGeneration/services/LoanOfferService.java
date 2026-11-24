package tz.com.microfinace.documentGeneration.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.DocumentManagement.entities.DocumentType;
import tz.com.microfinace.DocumentManagement.entities.Upload;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.SecureTokens;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.dto.DeliveryRequest;
import tz.com.microfinace.documentGeneration.dto.KeyFacts;
import tz.com.microfinace.documentGeneration.dto.LoanOfferResponse;
import tz.com.microfinace.documentGeneration.dto.OfferIntegrity;
import tz.com.microfinace.documentGeneration.entities.DeliveryChannel;
import tz.com.microfinace.documentGeneration.entities.KeyFactsDelivery;
import tz.com.microfinace.documentGeneration.entities.LoanOffer;
import tz.com.microfinace.documentGeneration.entities.OfferStatus;
import tz.com.microfinace.documentGeneration.entities.SignatureMethod;
import tz.com.microfinace.documentGeneration.repositories.LoanOfferRepository;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.services.LoanOffers;
import tz.com.microfinace.loans.services.OfferSignatures;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.Notifier;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Loan offer letters and e-signature (FR-LON-11, BP-21, BP-64): issue the offer with its key facts statement, send the
 * customer a one-time code to the phone on file, and sign: the signed, image-based copy goes to the document vault
 * with its SHA-256 and the application is accepted. A scanned wet signature is the paper alternative.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoanOfferService implements OfferSignatures {
    static final int OTP_MINUTES = 10, MAX_ATTEMPTS = 5, MAX_SENDS = 3, RESEND_SECONDS = 60;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final LoanOfferRepository offerRepository;
    private final LoanOffers loanOffers;
    private final CustomerService customerService;
    private final TenantService tenantService;
    private final KeyFactsBuilder keyFactsBuilder;
    private final FileService fileService;
    private final Notifier notifier;
    private final OfferSms offerSms;
    private final tz.com.microfinace.documentGeneration.repositories.KeyFactsDeliveryRepository deliveryRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DocumentSigner documentSigner;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CustomerAccessNeeds accessNeeds;

    @Transactional
    public LoanOfferResponse issue(UUID applicationId, String language, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate today = LocalDate.now();
        LoanOffers.Terms terms = loanOffers.terms(tenantId, applicationId, today);
        if (terms.status() != ApplicationStatus.APPROVED) {
            throw new AfriException("Offers are issued for approved applications; this one is " + terms.status(), ResponseEnum.VALIDATION_ERROR);
        }
        if (today.isAfter(terms.offerExpiresOn())) {
            throw new AfriException("The approval's offer period ended on " + terms.offerExpiresOn(), ResponseEnum.VALIDATION_ERROR);
        }
        CustomerContactView customer = customerService.getContact(tenantId, terms.customerId());
        String lang = language != null ? language : "sw".equals(customer.preferredLanguage()) ? "sw" : "en";
        // an unsigned earlier offer (e.g. in the other language) is replaced
        offerRepository.findByTenantIdAndApplicationIdOrderByCreatedAtDesc(tenantId, applicationId).stream()
                .filter(o -> o.getStatus() == OfferStatus.ISSUED).forEach(o -> {
                    o.setStatus(OfferStatus.SUPERSEDED);
                    offerRepository.save(o);
                });
        TenantResponse tenant = tenantService.getTenant(tenantId);
        String offerNo = DocumentNumbers.next("OF", no -> offerRepository.existsByTenantIdAndOfferNo(tenantId, no));
        KeyFacts facts = keyFactsBuilder.build(offerNo, terms, customer, tenant, lang, today);
        byte[] pdf = OfferPdf.offer(facts);
        Upload file = fileService.uploadFileBase64(Base64.getEncoder().encodeToString(pdf), "Loan offer " + offerNo + " for " + terms.applicationNo(),
                DocumentType.LOAN_AGREEMENT, ctx);

        LoanOffer o = new LoanOffer();
        o.setTenantId(tenantId);
        o.setApplicationId(applicationId);
        o.setApplicationNo(terms.applicationNo());
        o.setCustomerId(terms.customerId());
        o.setOfferNo(offerNo);
        o.setStatus(OfferStatus.ISSUED);
        o.setLanguage(lang);
        o.setExpiresOn(terms.offerExpiresOn());
        o.setKeyFacts(JSON.writeValueAsString(facts));
        o.setOfferFileId(file.getId());
        o.setOfferSha256(sha256(pdf));
        o.setCreatedBy(ctx.userId());
        o = offerRepository.save(o);
        notifier.notify(tenantId, terms.customerId(), NotificationEvent.LOAN_OFFER_ISSUED, "OFFER:" + o.getId(), Map.of(
                "applicationNo", terms.applicationNo(), "amount", money(facts.amount()), "currency", facts.currency(),
                "totalPayable", money(facts.totalPayable()), "instalments", String.valueOf(facts.instalments()),
                "instalmentAmount", money(facts.instalmentAmount()), "apr", facts.apr() == null ? "-" : facts.apr().setScale(2, RoundingMode.HALF_UP).toPlainString(),
                "expiresOn", facts.expiresOn().toString()));
        log.info("Offer {} issued for {} by {}", offerNo, terms.applicationNo(), ctx.userId());
        return response(o);
    }

    /** Sends the signing code to the customer's phone on file; the SMS repeats the key figures being signed. */
    @Transactional
    public LoanOfferResponse sendCode(UUID offerId, AuthContext ctx) {
        LoanOffer o = issued(offerId, ctx);
        requireDelivered(o);
        CustomerContactView customer = customerService.getContact(o.getTenantId(), o.getCustomerId());
        if (customer.phone() == null || customer.phone().isBlank()) {
            throw new AfriException("The customer has no phone number on file; sign on paper and upload the scan", ResponseEnum.VALIDATION_ERROR);
        }
        if (!offerSms.configured()) {
            throw new AfriException("SMS is not configured (NOTIFICATION_SMS_CLIENT_ID); sign on paper and upload the scan", ResponseEnum.VALIDATION_ERROR);
        }
        if (o.getOtpSends() >= MAX_SENDS) throw new AfriException("Too many codes sent for this offer; issue it again", ResponseEnum.VALIDATION_ERROR);
        if (o.getOtpSentAt() != null && o.getOtpSentAt().plusSeconds(RESEND_SECONDS).isAfter(LocalDateTime.now())) {
            throw new AfriException("Wait a minute before sending another code", ResponseEnum.VALIDATION_ERROR);
        }
        KeyFacts k = JSON.readValue(o.getKeyFacts(), KeyFacts.class);
        String code = SecureTokens.newCode();
        boolean sw = "sw".equals(o.getLanguage());
        String text = sw
                ? k.lender() + ": namba " + code + " ni sahihi yako ya ofa " + o.getOfferNo() + ": " + k.currency() + " " + money(k.amount())
                + ", jumla ya kulipa " + k.currency() + " " + money(k.totalPayable()) + ", marejesho " + k.instalments() + ". Inafanya kazi dakika "
                + OTP_MINUTES + ". Itumie tu kusaini."
                : k.lender() + ": code " + code + " signs loan offer " + o.getOfferNo() + ": " + k.currency() + " " + money(k.amount())
                + ", total to repay " + k.currency() + " " + money(k.totalPayable()) + " in " + k.instalments() + " instalments. Valid "
                + OTP_MINUTES + " minutes. Use it only to sign.";
        offerSms.send(customer.phone(), text);
        o.setOtpHash(SecureTokens.hash(code));
        o.setOtpSentAt(LocalDateTime.now());
        o.setOtpSends(o.getOtpSends() + 1);
        o.setOtpAttempts(0);
        o.setOtpPhoneMasked(mask(customer.phone()));
        return response(offerRepository.save(o));
    }

    /** Signs with the code; the customer must confirm they understood the key facts. Wrong codes count; five end the code. */
    @Transactional(noRollbackFor = AfriException.class)
    public LoanOfferResponse sign(UUID offerId, String code, boolean acknowledged, String ip, AuthContext ctx) {
        LoanOffer o = issued(offerId, ctx);
        requireDelivered(o);
        requireAcknowledged(acknowledged);
        if (o.getOtpHash() == null) throw new AfriException("Send the customer a signing code first", ResponseEnum.VALIDATION_ERROR);
        if (o.getOtpSentAt().plusMinutes(OTP_MINUTES).isBefore(LocalDateTime.now()) || o.getOtpAttempts() >= MAX_ATTEMPTS) {
            throw new AfriException("The code has expired; send a new one", ResponseEnum.VALIDATION_ERROR);
        }
        if (!o.getOtpHash().equals(SecureTokens.hash(code == null ? "" : code.trim()))) {
            o.setOtpAttempts(o.getOtpAttempts() + 1);
            offerRepository.save(o);
            int left = MAX_ATTEMPTS - o.getOtpAttempts();
            throw new AfriException(left > 0 ? "The code is not right; " + left + " attempt(s) left" : "The code is not right; send a new one",
                    ResponseEnum.VALIDATION_ERROR);
        }
        byte[] offer = storedOffer(o, ctx);
        LocalDateTime now = LocalDateTime.now();
        accept(o);
        byte[] signed = OfferPdf.signed(offer, new OfferPdf.Signature("One-time code by SMS (OTP)", STAMP.format(now), o.getOtpPhoneMasked(),
                String.valueOf(ctx.userId()), o.getOfferSha256(), o.getOfferNo() + " / " + o.getApplicationNo()), "SIGNED " + o.getOfferNo());
        if (documentSigner != null) { // the institution's electronic seal over the signed copy (PAdES, key in Vault)
            var tenant = tenantService.getTenant(o.getTenantId());
            signed = documentSigner.seal(o.getTenantId(), tenant.getLegalName(), tenant.getCountryCode(), signed,
                    "Loan offer " + o.getOfferNo() + " accepted by one-time code");
        }
        Upload file = fileService.uploadFileBase64(Base64.getEncoder().encodeToString(signed), "Signed loan offer " + o.getOfferNo(),
                DocumentType.LOAN_AGREEMENT, ctx);
        o.setOtpHash(null); // a code signs once
        return signedBy(o, SignatureMethod.OTP, now, file.getId(), sha256(signed), ip, ctx);
    }

    /** Paper alternative: the customer signed the printed offer; the scan is the signed copy. */
    @Transactional
    public LoanOfferResponse wetSignature(UUID offerId, UUID fileId, boolean acknowledged, String ip, AuthContext ctx) {
        LoanOffer o = issued(offerId, ctx);
        requireDelivered(o);
        requireAcknowledged(acknowledged);
        Upload upload = fileService.getFileById(fileId.toString(), ctx);
        if (upload == null) throw new AfriException("Upload the signed scan first (type LOAN_AGREEMENT)", ResponseEnum.NOT_FOUND);
        if (upload.getId().equals(o.getOfferFileId())) throw new AfriException("That is the unsigned offer; upload the signed scan", ResponseEnum.VALIDATION_ERROR);
        byte[] scan = fileService.downloadBase64File(fileId.toString(), ctx).getBytes();
        accept(o);
        return signedBy(o, SignatureMethod.WET_SIGNATURE, LocalDateTime.now(), fileId, sha256(scan), ip, ctx);
    }

    /** The key facts as spoken sentences in the offer's language: to read aloud, record, or play (BP-64 step 4). */
    @Transactional(readOnly = true)
    public String script(UUID offerId, AuthContext ctx) {
        LoanOffer o = find(offerId, ctx);
        return KeyFactsScript.spoken(JSON.readValue(o.getKeyFacts(), KeyFacts.class), complaintsPhone(o));
    }

    /**
     * Records that the customer received the key facts, in the offer's language (BP-64 step 4): printed, read aloud,
     * an audio recording (kept), in the app, or by SMS (sent now). Signing needs at least one.
     */
    @Transactional
    public List<KeyFactsDelivery> deliver(UUID offerId, DeliveryRequest r, AuthContext ctx) {
        LoanOffer o = issued(offerId, ctx);
        if (r == null || r.channel() == null) throw new AfriException("Give the channel: PRINTED, SMS, READ_ALOUD, AUDIO_RECORDING or APP", ResponseEnum.VALIDATION_ERROR);
        String lang = r.language() == null ? o.getLanguage() : r.language().trim().toLowerCase();
        if (!lang.equals(o.getLanguage())) {
            throw new AfriException("The statement is in " + o.getLanguage() + "; issue the offer in " + lang + " to deliver it in that language",
                    ResponseEnum.VALIDATION_ERROR);
        }
        KeyFacts k = JSON.readValue(o.getKeyFacts(), KeyFacts.class);
        String script = null;
        switch (r.channel()) {
            case SMS -> {
                CustomerContactView customer = customerService.getContact(o.getTenantId(), o.getCustomerId());
                if (customer.phone() == null || customer.phone().isBlank()) throw new AfriException("The customer has no phone number on file", ResponseEnum.VALIDATION_ERROR);
                if (!offerSms.configured()) throw new AfriException("SMS is not configured (NOTIFICATION_SMS_CLIENT_ID)", ResponseEnum.VALIDATION_ERROR);
                script = KeyFactsScript.sms(k);
                offerSms.send(customer.phone(), script);
            }
            case READ_ALOUD -> script = KeyFactsScript.spoken(k, complaintsPhone(o));
            case AUDIO_RECORDING -> {
                if (r.audioFileId() == null || fileService.getFileById(r.audioFileId().toString(), ctx) == null) {
                    throw new AfriException("Upload the recording of the key facts first and give its file id", ResponseEnum.VALIDATION_ERROR);
                }
                script = KeyFactsScript.spoken(k, complaintsPhone(o));
            }
            case PRINTED, APP -> { }
        }
        KeyFactsDelivery d = new KeyFactsDelivery();
        d.setTenantId(o.getTenantId());
        d.setOfferId(o.getId());
        d.setChannel(r.channel());
        d.setLanguage(lang);
        d.setAudioFileId(r.channel() == DeliveryChannel.AUDIO_RECORDING ? r.audioFileId() : null);
        d.setScriptSha256(script == null ? null : sha256(script.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        d.setNote(r.note() == null || r.note().isBlank() ? null : r.note().trim());
        d.setCreatedBy(ctx.userId());
        deliveryRepository.save(d);
        return deliveryRepository.findByOfferIdOrderByCreatedAt(o.getId());
    }

    @Transactional(readOnly = true)
    public List<KeyFactsDelivery> deliveries(UUID offerId, AuthContext ctx) {
        return deliveryRepository.findByOfferIdOrderByCreatedAt(find(offerId, ctx).getId());
    }

    private void requireDelivered(LoanOffer o) {
        if (!deliveryRepository.existsByOfferId(o.getId())) {
            throw new AfriException("Explain the key facts to the customer first and record how (printed, read aloud, audio, SMS or app)",
                    ResponseEnum.VALIDATION_ERROR);
        }
        java.util.Set<DeliveryChannel> fit = accessNeeds == null ? java.util.Set.of() : accessNeeds.acceptableDeliveries(o.getTenantId(), o.getCustomerId());
        if (!fit.isEmpty() && deliveryRepository.findByOfferIdOrderByCreatedAt(o.getId()).stream().noneMatch(d -> fit.contains(d.getChannel()))) {
            throw new AfriException("The customer's recorded accessibility needs call for the key facts as " + fit.stream().map(Enum::name).sorted()
                    .collect(java.util.stream.Collectors.joining(" or ")) + "; deliver them that way before signing", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private String complaintsPhone(LoanOffer o) {
        KeyFacts k = JSON.readValue(o.getKeyFacts(), KeyFacts.class);
        return k.lenderPhone() == null ? "-" : k.lenderPhone();
    }

    @Transactional
    public LoanOfferResponse decline(UUID offerId, String reason, AuthContext ctx) {
        LoanOffer o = issued(offerId, ctx);
        loanOffers.decline(o.getTenantId(), o.getApplicationId(), reason);
        o.setStatus(OfferStatus.DECLINED);
        o.setDeclineReason(reason.trim());
        o.setOtpHash(null);
        return response(offerRepository.save(o));
    }

    @Transactional(readOnly = true)
    public LoanOfferResponse get(UUID offerId, AuthContext ctx) {
        return response(find(offerId, ctx));
    }

    @Transactional(readOnly = true)
    public List<LoanOfferResponse> forApplication(UUID applicationId, AuthContext ctx) {
        return offerRepository.findByTenantIdAndApplicationIdOrderByCreatedAtDesc(requireTenant(ctx), applicationId).stream().map(this::response).toList();
    }

    /** The PDF, after checking it still matches the hash recorded when it was made. */
    @Transactional(readOnly = true)
    public byte[] document(UUID offerId, boolean signed, AuthContext ctx) {
        LoanOffer o = find(offerId, ctx);
        if (!signed) return storedOffer(o, ctx);
        if (o.getSignedFileId() == null) throw new AfriException("The offer is not signed", ResponseEnum.NOT_FOUND);
        byte[] bytes = fileService.downloadBase64File(o.getSignedFileId().toString(), ctx).getBytes();
        if (!sha256(bytes).equals(o.getSignedSha256())) {
            throw new AfriException("The stored signed copy no longer matches the hash recorded at signing; report this to compliance",
                    ResponseEnum.FAILED);
        }
        return bytes;
    }

    @Transactional(readOnly = true)
    public OfferIntegrity verify(UUID offerId, AuthContext ctx) {
        LoanOffer o = find(offerId, ctx);
        Boolean offerOk = sha256(fileService.downloadBase64File(o.getOfferFileId().toString(), ctx).getBytes()).equals(o.getOfferSha256());
        Boolean signedOk = o.getSignedFileId() == null ? null
                : sha256(fileService.downloadBase64File(o.getSignedFileId().toString(), ctx).getBytes()).equals(o.getSignedSha256());
        DocumentSigner.Verification seal = o.getSignedFileId() == null || o.getSignatureMethod() != SignatureMethod.OTP ? null
                : DocumentSigner.verify(fileService.downloadBase64File(o.getSignedFileId().toString(), ctx).getBytes());
        return new OfferIntegrity(o.getOfferNo(), offerOk, signedOk, o.getOfferSha256(), o.getSignedSha256(),
                seal == null ? null : seal.signed(), seal == null ? null : seal.intact(), seal == null ? null : seal.signer());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isSigned(UUID tenantId, UUID applicationId) {
        return offerRepository.existsByTenantIdAndApplicationIdAndStatus(tenantId, applicationId, OfferStatus.SIGNED);
    }

    // ---------------------------------------------------------------- helpers

    private void accept(LoanOffer o) {
        try {
            loanOffers.accept(o.getTenantId(), o.getApplicationId());
        } catch (AfriException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("The offer expired")) {
                o.setStatus(OfferStatus.EXPIRED);
                o.setOtpHash(null);
                offerRepository.save(o);
            }
            throw e;
        }
    }

    private LoanOfferResponse signedBy(LoanOffer o, SignatureMethod method, LocalDateTime at, UUID fileId, String sha, String ip, AuthContext ctx) {
        o.setStatus(OfferStatus.SIGNED);
        o.setSignatureMethod(method);
        o.setSignedAt(at);
        o.setSignedWith(ctx.userId());
        o.setSignerIp(ip);
        o.setAcknowledged(true);
        o.setSignedFileId(fileId);
        o.setSignedSha256(sha);
        log.info("Offer {} signed ({}) with {}", o.getOfferNo(), method, ctx.userId());
        return response(offerRepository.save(o));
    }

    private byte[] storedOffer(LoanOffer o, AuthContext ctx) {
        byte[] bytes = fileService.downloadBase64File(o.getOfferFileId().toString(), ctx).getBytes();
        if (!sha256(bytes).equals(o.getOfferSha256())) {
            throw new AfriException("The stored offer no longer matches the one issued; issue the offer again and report this to compliance",
                    ResponseEnum.FAILED);
        }
        return bytes;
    }

    /** An offer still open for signing; past its date it becomes EXPIRED. */
    private LoanOffer issued(UUID offerId, AuthContext ctx) {
        LoanOffer o = find(offerId, ctx);
        if (o.getStatus() == OfferStatus.ISSUED && LocalDate.now().isAfter(o.getExpiresOn())) {
            o.setStatus(OfferStatus.EXPIRED);
            offerRepository.save(o);
        }
        if (o.getStatus() != OfferStatus.ISSUED) throw new AfriException("The offer is " + o.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return o;
    }

    private LoanOffer find(UUID offerId, AuthContext ctx) {
        return offerRepository.findByIdAndTenantId(offerId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Offer not found", ResponseEnum.NOT_FOUND));
    }

    private static void requireAcknowledged(boolean acknowledged) {
        if (!acknowledged) {
            throw new AfriException("The customer must confirm they understood the key facts before signing", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private LoanOfferResponse response(LoanOffer o) {
        return new LoanOfferResponse(o.getId(), o.getOfferNo(), o.getApplicationId(), o.getApplicationNo(), o.getCustomerId(), o.getStatus(),
                o.getLanguage(), o.getExpiresOn(), o.getOfferFileId(), o.getOfferSha256(), o.getOtpSentAt(), o.getOtpPhoneMasked(),
                o.getSignatureMethod(), o.getSignedAt(), o.getSignedWith(), o.isAcknowledged(), o.getSignedFileId(), o.getSignedSha256(),
                o.getDeclineReason(), o.getCreatedBy(), o.getCreatedAt(), JSON.readValue(o.getKeyFacts(), KeyFacts.class));
    }

    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String mask(String phone) {
        String d = phone.replaceAll("[^0-9]", "");
        return d.length() <= 4 ? "****" : "*".repeat(d.length() - 3) + d.substring(d.length() - 3);
    }

    private static String money(BigDecimal v) {
        return v == null ? "-" : String.format(java.util.Locale.ENGLISH, "%,.2f", v);
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Offers belong to an institution; sign in as its staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
