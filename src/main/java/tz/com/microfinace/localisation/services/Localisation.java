package tz.com.microfinace.localisation.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.documentGeneration.entities.DeliveryChannel;
import tz.com.microfinace.documentGeneration.services.CustomerAccessNeeds;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;
import tz.com.microfinace.localisation.entities.CustomerAccessibility;
import tz.com.microfinace.localisation.entities.Holiday;
import tz.com.microfinace.localisation.entities.TranslationOverride;
import tz.com.microfinace.localisation.repositories.CustomerAccessibilityRepository;
import tz.com.microfinace.localisation.repositories.HolidayRepository;
import tz.com.microfinace.localisation.repositories.TranslationOverrideRepository;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.DefaultTemplates;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Localisation and rollout readiness (BP-79): the country packs and holidays, UI string bundles with the institution's
 * own wording and the coverage of every language it serves (UI, SMS templates), customers' accessibility needs, and
 * the readiness review a new country's first institution goes through before go-live.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Localisation implements CustomerAccessNeeds {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String BASE = "en";
    private static final Map<String, Map<String, String>> BUNDLES = new ConcurrentHashMap<>();

    private final HolidayRepository holidayRepository;
    private final TranslationOverrideRepository translationRepository;
    private final CustomerAccessibilityRepository accessibilityRepository;
    private final TenantService tenantService;
    private final IntegrationSecrets integrationSecrets;
    @PersistenceContext
    private EntityManager entityManager;

    public record HolidayRequest(LocalDate date, String name) {
    }

    public record TranslationRequest(String locale, String key, String text) {
    }

    public record AccessibilityRequest(Set<CustomerAccessibility.Need> needs, String support, Boolean consent) {
    }

    public record Bundle(String locale, String direction, String fallback, Map<String, String> messages) {
    }

    public record LanguageCoverage(String locale, int uiKeys, List<String> uiMissing, int smsEvents, List<String> smsMissing, int percent) {
    }

    public record ReadinessItem(String workstream, String item, boolean ok, String detail) {
    }

    // ---------------------------------------------------------------- country packs and holidays

    public Collection<CountryPacks.Pack> packs() {
        return CountryPacks.all();
    }

    /** The pack's holidays of the year that are not on the calendar yet (moveable ones are added by hand). */
    @Transactional
    public List<Holiday> applyHolidays(int year, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        CountryPacks.Pack p = pack(tenantId);
        CountryPacks.holidaysOf(p, year).forEach((date, name) -> {
            if (holidayRepository.existsByTenantIdAndDate(tenantId, date)) return;
            Holiday h = new Holiday();
            h.setTenantId(tenantId);
            h.setDate(date);
            h.setName(name);
            h.setSource("PACK v" + p.version());
            h.setCreatedBy(ctx.userId());
            holidayRepository.save(h);
        });
        return holidays(year, ctx);
    }

    @Transactional
    public Holiday addHoliday(HolidayRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.date() == null || r.name() == null || r.name().isBlank()) throw new AfriException("Give the date and the name", ResponseEnum.VALIDATION_ERROR);
        if (holidayRepository.existsByTenantIdAndDate(tenantId, r.date())) throw new AfriException(r.date() + " is already a holiday", ResponseEnum.VALIDATION_ERROR);
        Holiday h = new Holiday();
        h.setTenantId(tenantId);
        h.setDate(r.date());
        h.setName(r.name().trim());
        h.setSource("INSTITUTION");
        h.setCreatedBy(ctx.userId());
        return holidayRepository.save(h);
    }

    @Transactional
    public void removeHoliday(UUID id, AuthContext ctx) {
        Holiday h = holidayRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Holiday not found", ResponseEnum.NOT_FOUND));
        if (!h.getDate().isAfter(LocalDate.now())) throw new AfriException("A past holiday stays: postings and due dates relied on it", ResponseEnum.VALIDATION_ERROR);
        holidayRepository.delete(h);
    }

    @Transactional(readOnly = true)
    public List<Holiday> holidays(int year, AuthContext ctx) {
        return holidayRepository.findByTenantIdAndDateBetweenOrderByDate(requireTenant(ctx), LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31));
    }

    // ---------------------------------------------------------------- translations

    /** The UI strings in a language: built-in, then the institution's own wording; English where a string is missing. */
    @Transactional(readOnly = true)
    public Bundle bundle(String locale, String institution) {
        String lang = locale == null ? BASE : locale.trim().toLowerCase(Locale.ROOT);
        Map<String, String> out = new TreeMap<>(base(BASE));
        out.putAll(base(lang));
        if (institution != null && !institution.isBlank()) {
            tenantService.activeIdByCode(institution.trim()).ifPresent(t -> translationRepository.findByTenantIdAndLocale(t, lang).forEach(o -> out.put(o.getKey(), o.getText())));
        }
        return new Bundle(lang, CountryPacks.RTL.contains(lang) ? "rtl" : "ltr", BASE, out);
    }

    @Transactional
    public TranslationOverride translate(TranslationRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.locale() == null || !r.locale().matches("[a-z]{2}") || r.key() == null || r.text() == null || r.text().isBlank()) {
            throw new AfriException("Give the language (two letters), the key and the text", ResponseEnum.VALIDATION_ERROR);
        }
        if (!base(BASE).containsKey(r.key())) throw new AfriException("No UI string " + r.key(), ResponseEnum.NOT_FOUND);
        Set<String> placeholders = placeholders(base(BASE).get(r.key()));
        if (!placeholders(r.text()).equals(placeholders)) throw new AfriException("Keep the placeholders " + placeholders, ResponseEnum.VALIDATION_ERROR);
        TranslationOverride t = translationRepository.findByTenantIdAndLocaleAndKey(tenantId, r.locale(), r.key()).orElseGet(TranslationOverride::new);
        t.setTenantId(tenantId);
        t.setLocale(r.locale());
        t.setKey(r.key());
        t.setText(r.text().trim());
        t.setCreatedBy(ctx.userId());
        return translationRepository.save(t);
    }

    /** For each language the institution serves: UI strings and SMS wordings still missing. */
    @Transactional(readOnly = true)
    public List<LanguageCoverage> coverage(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Set<String> languages = new LinkedHashSet<>(pack(tenantId).languages());
        try {
            String d = tenantService.getSettings(tenantId).getLocaleDefault();
            if (d != null) languages.add(d.toLowerCase(Locale.ROOT));
        } catch (AfriException e) {
            // no settings yet
        }
        List<LanguageCoverage> out = new ArrayList<>();
        for (String lang : languages) {
            Set<String> have = new HashSet<>(base(lang).keySet());
            translationRepository.findByTenantIdAndLocale(tenantId, lang).forEach(o -> have.add(o.getKey()));
            List<String> uiMissing = base(BASE).keySet().stream().filter(k -> !have.contains(k)).sorted().toList();
            Set<String> custom = new HashSet<>(entityManager.createQuery("select cast(t.event as String) from NotificationTemplate t where t.tenantId = :t and t.language = :l",
                    String.class).setParameter("t", tenantId).setParameter("l", lang).getResultList());
            List<String> smsMissing = Arrays.stream(NotificationEvent.values()).filter(e -> !DefaultTemplates.has(e, lang) && !custom.contains(e.name())).map(Enum::name).toList();
            int total = base(BASE).size() + NotificationEvent.values().length;
            out.add(new LanguageCoverage(lang, base(BASE).size(), uiMissing, NotificationEvent.values().length, smsMissing,
                    (int) Math.floor((total - uiMissing.size() - smsMissing.size()) * 100.0 / total)));
        }
        return out;
    }

    static Map<String, String> base(String lang) {
        return BUNDLES.computeIfAbsent(lang, l -> {
            ClassPathResource r = new ClassPathResource("i18n/ui_" + l + ".json");
            if (!r.exists()) return Map.of();
            try (InputStream in = r.getInputStream()) {
                return Map.copyOf(JSON.readValue(in, Map.class));
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read the " + l + " UI bundle", e);
            }
        });
    }

    private static Set<String> placeholders(String s) {
        Set<String> out = new TreeSet<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{[a-zA-Z]+}").matcher(s);
        while (m.find()) out.add(m.group());
        return out;
    }

    // ---------------------------------------------------------------- accessibility

    @Transactional
    public CustomerAccessibility setAccessibility(UUID customerId, AccessibilityRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.needs() == null) throw new AfriException("Give the needs (an empty list clears them)", ResponseEnum.VALIDATION_ERROR);
        if (!Boolean.TRUE.equals(r.consent()) && !r.needs().isEmpty()) {
            throw new AfriException("Record needs only with the customer's agreement (they are personal data about health)", ResponseEnum.VALIDATION_ERROR);
        }
        if (entityManager.createQuery("select count(c) from Customer c where c.id = :id and c.tenantId = :t", Long.class).setParameter("id", customerId)
                .setParameter("t", tenantId).getSingleResult() == 0) throw new AfriException("Customer not found", ResponseEnum.NOT_FOUND);
        CustomerAccessibility a = accessibilityRepository.findByTenantIdAndCustomerId(tenantId, customerId).orElseGet(CustomerAccessibility::new);
        a.setTenantId(tenantId);
        a.setCustomerId(customerId);
        a.setNeeds(String.join(",", r.needs().stream().map(Enum::name).sorted().toList()));
        a.setSupport(r.support() == null || r.support().isBlank() ? null : r.support().trim());
        a.setRecordedWithConsent(Boolean.TRUE.equals(r.consent()));
        a.setCreatedBy(ctx.userId());
        return accessibilityRepository.save(a);
    }

    @Transactional(readOnly = true)
    public Optional<CustomerAccessibility> accessibility(UUID customerId, AuthContext ctx) {
        return accessibilityRepository.findByTenantIdAndCustomerId(requireTenant(ctx), customerId);
    }

    /** Cannot read (sight or literacy): spoken; cannot hear: written; both: any, with the support person noted. */
    @Override
    @Transactional(readOnly = true)
    public Set<DeliveryChannel> acceptableDeliveries(UUID tenantId, UUID customerId) {
        Set<String> needs = accessibilityRepository.findByTenantIdAndCustomerId(tenantId, customerId).map(a -> Set.of(a.getNeeds().split(","))).orElse(Set.of());
        boolean cannotRead = needs.contains("VISUAL") || needs.contains("LITERACY"), cannotHear = needs.contains("HEARING");
        if (cannotRead == cannotHear) return Set.of();
        return cannotRead ? EnumSet.of(DeliveryChannel.READ_ALOUD, DeliveryChannel.AUDIO_RECORDING) : EnumSet.of(DeliveryChannel.PRINTED, DeliveryChannel.SMS, DeliveryChannel.APP);
    }

    // ---------------------------------------------------------------- readiness (BP-79)

    @Transactional(readOnly = true)
    public List<ReadinessItem> readiness(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        TenantResponse t = tenantService.getTenant(tenantId);
        Optional<CountryPacks.Pack> pack = CountryPacks.of(t.getCountryCode());
        TenantSettingsDto s;
        try {
            s = tenantService.getSettings(tenantId);
        } catch (AfriException e) {
            s = null;
        }
        List<ReadinessItem> out = new ArrayList<>();
        // 1 legal and regulatory
        out.add(item("Legal and regulatory", "Licence number and regulator", !blank(t.getLicenceNo()) && !blank(t.getRegulator()), t.getLicenceNo() + ", " + t.getRegulator()));
        out.add(item("Legal and regulatory", "Retention rules", count("select count(r) from RetentionRule r where r.tenantId = :t", tenantId) > 0, null));
        out.add(item("Legal and regulatory", "AML settings", count("select count(a) from AmlSettings a where a.tenantId = :t", tenantId) > 0, null));
        // 2 country pack
        out.add(item("Country pack", "Country pack for " + t.getCountryCode(), pack.isPresent(), pack.map(p -> "version " + p.version()).orElse("no pack: build one first")));
        String currency = s == null ? null : s.getBaseCurrency();
        out.add(item("Country pack", "Base currency", pack.isPresent() && pack.get().currency().equals(currency), currency + (pack.isPresent() ? " (pack: " + pack.get().currency() + ")" : "")));
        out.add(item("Country pack", "Time zone and fiscal year", s != null && !blank(s.getTimeZone()) && s.getFiscalYearStartMonth() != null,
                s == null ? "no settings" : s.getTimeZone() + ", fiscal year from month " + s.getFiscalYearStartMonth()));
        int year = LocalDate.now().getYear();
        long holidays = holidayRepository.findByTenantIdAndDateBetweenOrderByDate(tenantId, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)).size();
        int expected = pack.map(p -> CountryPacks.holidaysOf(p, year).size()).orElse(1);
        out.add(item("Country pack", "Holidays of " + year, holidays >= expected, holidays + " on the calendar; the pack has " + expected + " fixed"
                + pack.map(p -> ", add " + String.join(", ", p.moveableToAdd())).orElse("")));
        out.add(item("Country pack", "Tax rules", count("select count(r) from TaxRule r where r.tenantId = :t and r.status = tz.com.microfinace.tax.entities.TaxRule.Status.ACTIVE",
                tenantId) > 0, null));
        out.add(item("Country pack", "Regulatory calendar", count("select count(o) from RegulatoryObligation o where o.tenantId = :t and o.active = true", tenantId) > 0, null));
        // 3 payments
        boolean rail = count("select count(r) from RailSettings r where r.tenantId = :t", tenantId) > 0;
        long collected = count("select count(p) from PaymentCollection p where p.tenantId = :t and p.status = tz.com.microfinace.payments.entities.CollectionStatus.POSTED", tenantId);
        out.add(item("Payments", "Mobile money or bank rail connected", rail || collected > 0, (rail ? "rail set up" : "no rail") + ", " + collected + " mobile money collection(s)"));
        // 4 identity and bureau
        boolean bureau;
        try {
            bureau = integrationSecrets.metadata(tenantId, "credit-bureau").stored();
        } catch (RuntimeException e) {
            bureau = false;
        }
        out.add(item("Identity and bureau", "Credit bureau credentials", bureau, null));
        // 5 language and accessibility
        for (LanguageCoverage c : coverage(ctx)) {
            out.add(item("Language and accessibility", "Translations: " + c.locale(), c.uiMissing().isEmpty() && c.smsMissing().isEmpty(),
                    c.percent() + "% (" + c.uiMissing().size() + " UI string(s), " + c.smsMissing().size() + " SMS wording(s) missing)"));
        }
        out.add(item("Language and accessibility", "USSD short code", count("select count(u) from UssdServiceCode u where u.tenantId = :t", tenantId) > 0, null));
        out.add(item("Language and accessibility", "WCAG check of the web and mobile UIs", false, "done on the UI releases (not in this service): attach the audit report"));
        // 6 infrastructure
        out.add(item("Infrastructure", "Data residency region", !blank(t.getHomeRegion()), t.getHomeRegion()));
        // 7 pilot
        long customers = count("select count(c) from Customer c where c.tenantId = :t", tenantId);
        LocalDate lastEod = entityManager.createQuery("select max(r.businessDate) from EodRun r where r.tenantId = :t and r.status = tz.com.microfinace.eod.entities.EodRunStatus.COMPLETED",
                LocalDate.class).setParameter("t", tenantId).getSingleResult();
        out.add(item("Pilot", "Customers on the platform and end of day running", customers > 0 && lastEod != null && !lastEod.isBefore(LocalDate.now().minusDays(3)),
                customers + " customer(s), last completed end of day " + lastEod));
        return out;
    }

    private long count(String jpql, UUID tenantId) {
        return entityManager.createQuery(jpql, Long.class).setParameter("t", tenantId).getSingleResult();
    }

    private static ReadinessItem item(String workstream, String item, boolean ok, String detail) {
        return new ReadinessItem(workstream, item, ok, detail);
    }

    private CountryPacks.Pack pack(UUID tenantId) {
        String country = tenantService.getTenant(tenantId).getCountryCode();
        return CountryPacks.of(country).orElseThrow(() -> new AfriException("No country pack for " + country, ResponseEnum.NOT_FOUND));
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
