package tz.com.microfinace.privacy.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.privacy.dto.ConsentDtos.*;
import tz.com.microfinace.privacy.entities.*;
import tz.com.microfinace.privacy.repositories.ConsentPurposeRepository;
import tz.com.microfinace.privacy.repositories.ConsentRecordRepository;
import tz.com.microfinace.privacy.repositories.ConsentTextRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The consent ledger (BP-48, FR-CUS-05, US-21-05): purposes and their versioned texts, each customer's grants,
 * refusals and withdrawals with text version, channel and evidence, and the check services make before using data.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsentService implements ConsentLedger {
    public static final String MARKETING = "MARKETING";

    /** Purposes every institution starts with; consent texts in English and Swahili. */
    record Default(String code, String name, LegalBasis basis, Integer expiryDays, String en, String sw) {
    }

    static final List<Default> DEFAULTS = List.of(
            new Default("CREDIT_BUREAU", "Credit bureau checks", LegalBasis.CONSENT, 365,
                    "I agree that the institution may obtain my credit report from a licensed credit reference bureau to assess my loan applications.",
                    "Nakubali taasisi ipate taarifa zangu za mikopo kutoka kampuni ya taarifa za mikopo iliyosajiliwa ili kutathmini maombi yangu ya mkopo."),
            new Default("ALTERNATIVE_DATA", "Alternative-data scoring", LegalBasis.CONSENT, 365,
                    "I agree that my mobile money history may be used to assess my creditworthiness.",
                    "Nakubali historia yangu ya pesa kwa simu itumike kutathmini uwezo wangu wa kukopa."),
            new Default(MARKETING, "Marketing messages", LegalBasis.CONSENT, null,
                    "I agree to receive messages about new products and offers. I can withdraw at any time.",
                    "Nakubali kupokea ujumbe kuhusu huduma na ofa mpya. Naweza kujitoa wakati wowote."),
            new Default("THIRD_PARTY_SHARING", "Sharing with partners", LegalBasis.CONSENT, 365,
                    "I agree that my data may be shared with the institution's insurance and payment partners for the services I use.",
                    "Nakubali taarifa zangu zishirikiwe na washirika wa bima na malipo wa taasisi kwa huduma ninazotumia."),
            new Default("LOAN_SERVICING", "Servicing my accounts and loans", LegalBasis.CONTRACT, null,
                    "Payment reminders and account messages are part of the contract and are sent regardless of marketing choices.",
                    "Vikumbusho vya malipo na ujumbe wa akaunti ni sehemu ya mkataba na hutumwa bila kujali uchaguzi wa matangazo."));

    private final ConsentPurposeRepository purposeRepository;
    private final ConsentTextRepository textRepository;
    private final ConsentRecordRepository recordRepository;
    private final CustomerService customerService;
    private final ApplicationEventPublisher eventPublisher;

    // ---------------------------------------------------------------- the ledger

    @Override
    @Transactional(readOnly = true)
    public boolean allows(UUID tenantId, UUID customerId, String purposeCode) {
        ConsentPurpose purpose = purposeRepository.findByTenantIdAndCode(tenantId, purposeCode).orElse(null);
        if (purpose == null) return DEFAULTS.stream().anyMatch(d -> d.code().equals(purposeCode) && d.basis() != LegalBasis.CONSENT);
        if (purpose.getLegalBasis() != LegalBasis.CONSENT) return true;
        return recordRepository.findFirstByTenantIdAndCustomerIdAndPurposeCodeOrderByCreatedAtDesc(tenantId, customerId, purposeCode)
                .map(r -> state(purpose, r).allowed()).orElse(false);
    }

    // ---------------------------------------------------------------- a customer's consents

    @Transactional
    public List<ConsentState> record(UUID customerId, ConsentRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ensureDefaults(tenantId, ctx.userId());
        CustomerContactView customer = customerService.getContact(tenantId, customerId); // also checks the customer is this institution's
        ConsentPurpose purpose = purposeRepository.findByTenantIdAndCode(tenantId, r.purpose().trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new AfriException("Unknown purpose " + r.purpose(), ResponseEnum.NOT_FOUND));
        if (!purpose.isActive()) throw new AfriException(purpose.getCode() + " is no longer in use", ResponseEnum.VALIDATION_ERROR);
        if (purpose.getLegalBasis() != LegalBasis.CONSENT) {
            throw new AfriException(purpose.getName() + " rests on " + purpose.getLegalBasis() + ", not on consent; there is nothing to grant or withdraw",
                    ResponseEnum.VALIDATION_ERROR);
        }
        ConsentRecord last = recordRepository.findFirstByTenantIdAndCustomerIdAndPurposeCodeOrderByCreatedAtDesc(tenantId, customerId, purpose.getCode())
                .orElse(null);
        if (r.decision() == Decision.WITHDRAW && (last == null || last.getStatus() != ConsentStatus.GRANTED)) {
            throw new AfriException("There is no consent to withdraw for " + purpose.getCode(), ResponseEnum.VALIDATION_ERROR);
        }
        String language = r.language() != null ? r.language() : "sw".equals(customer.preferredLanguage()) ? "sw" : "en";
        ConsentText text = r.decision() == Decision.WITHDRAW ? null
                : textRepository.findFirstByPurposeIdAndLanguageAndEffectiveFromLessThanEqualOrderByVersionNoDesc(purpose.getId(), language, LocalDate.now())
                .orElseThrow(() -> new AfriException("No " + language + " consent text for " + purpose.getCode(), ResponseEnum.VALIDATION_ERROR));
        if (r.decision() == Decision.GRANT && (r.evidenceRef() == null || r.evidenceRef().isBlank()) && r.channel() != ConsentChannel.MOBILE_APP) {
            throw new AfriException("Give the evidence of consent (signature file, OTP or call reference)", ResponseEnum.VALIDATION_ERROR);
        }

        ConsentRecord c = new ConsentRecord();
        c.setTenantId(tenantId);
        c.setCustomerId(customerId);
        c.setPurposeId(purpose.getId());
        c.setPurposeCode(purpose.getCode());
        c.setStatus(switch (r.decision()) {
            case GRANT -> ConsentStatus.GRANTED;
            case REFUSE -> ConsentStatus.REFUSED;
            case WITHDRAW -> ConsentStatus.WITHDRAWN;
        });
        if (text != null) {
            c.setTextId(text.getId());
            c.setTextVersion(text.getVersionNo());
            c.setLanguage(text.getLanguage());
        } else if (last != null) {
            c.setTextId(last.getTextId());
            c.setTextVersion(last.getTextVersion());
            c.setLanguage(last.getLanguage());
        }
        c.setChannel(r.channel());
        c.setEvidenceRef(r.evidenceRef() == null || r.evidenceRef().isBlank() ? null : r.evidenceRef().trim());
        if (c.getStatus() == ConsentStatus.GRANTED && purpose.getDefaultExpiryDays() != null) {
            c.setExpiresAt(LocalDateTime.now().plusDays(purpose.getDefaultExpiryDays()));
        }
        c.setCreatedBy(ctx.userId());
        recordRepository.save(c);
        if (c.getStatus() == ConsentStatus.GRANTED || c.getStatus() == ConsentStatus.WITHDRAWN) {
            eventPublisher.publishEvent(new ConsentChanged(c.getStatus() == ConsentStatus.GRANTED ? "CONSENT_GRANTED" : "CONSENT_WITHDRAWN",
                    tenantId, customerId, purpose.getCode()));
        }
        log.info("Consent {} {} for customer {} via {}", purpose.getCode(), c.getStatus(), customer.customerNo(), r.channel());
        return states(customerId, ctx);
    }

    /** Withdraws every granted consent (objection, erasure); returns the purposes withdrawn. */
    @Transactional
    public List<String> withdrawAll(UUID tenantId, UUID customerId, String reason, UUID actorId) {
        List<String> withdrawn = new ArrayList<>();
        for (ConsentPurpose p : purposeRepository.findByTenantIdOrderByCode(tenantId)) {
            ConsentRecord last = recordRepository.findFirstByTenantIdAndCustomerIdAndPurposeCodeOrderByCreatedAtDesc(tenantId, customerId, p.getCode())
                    .orElse(null);
            if (last == null || last.getStatus() != ConsentStatus.GRANTED) continue;
            ConsentRecord c = new ConsentRecord();
            c.setTenantId(tenantId);
            c.setCustomerId(customerId);
            c.setPurposeId(p.getId());
            c.setPurposeCode(p.getCode());
            c.setStatus(ConsentStatus.WITHDRAWN);
            c.setTextId(last.getTextId());
            c.setTextVersion(last.getTextVersion());
            c.setLanguage(last.getLanguage());
            c.setChannel(last.getChannel());
            c.setEvidenceRef(reason);
            c.setCreatedBy(actorId);
            recordRepository.save(c);
            eventPublisher.publishEvent(new ConsentChanged("CONSENT_WITHDRAWN", tenantId, customerId, p.getCode()));
            withdrawn.add(p.getCode());
        }
        return withdrawn;
    }

    @Transactional
    public List<ConsentState> states(UUID customerId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ensureDefaults(tenantId, ctx.userId());
        customerService.getContact(tenantId, customerId);
        List<ConsentState> out = new ArrayList<>();
        for (ConsentPurpose p : purposeRepository.findByTenantIdOrderByCode(tenantId)) {
            ConsentRecord last = recordRepository.findFirstByTenantIdAndCustomerIdAndPurposeCodeOrderByCreatedAtDesc(tenantId, customerId, p.getCode())
                    .orElse(null);
            out.add(last == null ? new ConsentState(p.getCode(), p.getName(), p.getLegalBasis(), null, p.getLegalBasis() != LegalBasis.CONSENT,
                    false, null, null, null, null) : state(p, last));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<ConsentHistory> history(UUID customerId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        customerService.getContact(tenantId, customerId);
        return recordRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, customerId).stream()
                .map(r -> new ConsentHistory(r.getId(), r.getPurposeCode(), r.getStatus(), r.getTextVersion(), r.getLanguage(), r.getChannel(),
                        r.getEvidenceRef(), r.getCreatedBy(), r.getCreatedAt(), r.getExpiresAt())).toList();
    }

    // ---------------------------------------------------------------- purposes and texts

    @Transactional
    public List<PurposeView> purposes(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ensureDefaults(tenantId, ctx.userId());
        return purposeRepository.findByTenantIdOrderByCode(tenantId).stream().map(this::view).toList();
    }

    @Transactional
    public PurposeView createPurpose(PurposeRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ensureDefaults(tenantId, ctx.userId());
        if (purposeRepository.findByTenantIdAndCode(tenantId, r.code()).isPresent()) {
            throw new AfriException("Purpose " + r.code() + " exists", ResponseEnum.VALIDATION_ERROR);
        }
        return view(purpose(tenantId, r.code(), r.name(), r.description(), r.legalBasis(), r.defaultExpiryDays(), ctx.userId()));
    }

    /** A new version of a purpose's text; material = consents to earlier versions are asked again. */
    @Transactional
    public PurposeView addText(String code, TextRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ConsentPurpose p = purposeRepository.findByTenantIdAndCode(tenantId, code.toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new AfriException("Unknown purpose " + code, ResponseEnum.NOT_FOUND));
        int next = textRepository.findFirstByPurposeIdAndLanguageOrderByVersionNoDesc(p.getId(), r.language()).map(ConsentText::getVersionNo).orElse(0) + 1;
        text(p, r.language(), next, r.text().trim(), r.effectiveFrom() == null ? LocalDate.now() : r.effectiveFrom(), r.material() && next > 1, ctx.userId());
        return view(p);
    }

    /** Gives an institution the default purposes and texts the first time consent is used. */
    void ensureDefaults(UUID tenantId, UUID actorId) {
        if (purposeRepository.existsByTenantId(tenantId)) return;
        for (Default d : DEFAULTS) {
            ConsentPurpose p = purpose(tenantId, d.code(), d.name(), null, d.basis(), d.expiryDays(), actorId);
            text(p, "en", 1, d.en(), LocalDate.now(), false, actorId);
            text(p, "sw", 1, d.sw(), LocalDate.now(), false, actorId);
        }
    }

    // ---------------------------------------------------------------- helpers

    private ConsentState state(ConsentPurpose p, ConsentRecord r) {
        ConsentStatus status = r.getStatus();
        if (status == ConsentStatus.GRANTED && r.getExpiresAt() != null && r.getExpiresAt().isBefore(LocalDateTime.now())) status = ConsentStatus.EXPIRED;
        boolean renewal = status == ConsentStatus.GRANTED && r.getLanguage() != null && r.getTextVersion() != null
                && textRepository.existsByPurposeIdAndLanguageAndMaterialTrueAndVersionNoGreaterThanAndEffectiveFromLessThanEqual(p.getId(), r.getLanguage(),
                r.getTextVersion(), LocalDate.now());
        boolean allowed = p.getLegalBasis() != LegalBasis.CONSENT || (status == ConsentStatus.GRANTED && !renewal);
        return new ConsentState(p.getCode(), p.getName(), p.getLegalBasis(), status, allowed, renewal, r.getTextVersion(), r.getCreatedAt(),
                r.getExpiresAt(), r.getChannel());
    }

    private ConsentPurpose purpose(UUID tenantId, String code, String name, String description, LegalBasis basis, Integer expiry, UUID actorId) {
        ConsentPurpose p = new ConsentPurpose();
        p.setTenantId(tenantId);
        p.setCode(code);
        p.setName(name);
        p.setDescription(description);
        p.setLegalBasis(basis);
        p.setDefaultExpiryDays(expiry);
        p.setCreatedBy(actorId);
        return purposeRepository.save(p);
    }

    private void text(ConsentPurpose p, String language, int version, String body, LocalDate from, boolean material, UUID actorId) {
        ConsentText t = new ConsentText();
        t.setTenantId(p.getTenantId());
        t.setPurposeId(p.getId());
        t.setLanguage(language);
        t.setVersionNo(version);
        t.setText(body);
        t.setEffectiveFrom(from);
        t.setMaterial(material);
        t.setCreatedBy(actorId);
        textRepository.save(t);
    }

    private PurposeView view(ConsentPurpose p) {
        return new PurposeView(p.getId(), p.getCode(), p.getName(), p.getDescription(), p.getLegalBasis(), p.getDefaultExpiryDays(), p.isActive(),
                textRepository.findByPurposeIdOrderByLanguageAscVersionNoDesc(p.getId()).stream()
                        .map(t -> new TextView(t.getId(), t.getLanguage(), t.getVersionNo(), t.getText(), t.getEffectiveFrom(), t.isMaterial())).toList());
    }

    public static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Privacy records belong to an institution; sign in as its staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
