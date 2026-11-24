package tz.com.microfinace.socialPerformance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.documentGeneration.services.OfferPdf;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.Notifier;
import tz.com.microfinace.socialPerformance.entities.*;
import tz.com.microfinace.socialPerformance.repositories.*;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Social and environmental performance (BP-66): profiles at onboarding and renewal, outcome surveys after loan cycles,
 * green and climate-exposure tags, and the quarterly report (outreach, outcomes, portfolio quality, climate, client
 * protection) the board reviews, exported with the metric codes the institution's frameworks use.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SocialPerformance {
    static final JsonMapper JSON = JsonMapper.builder().enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final SocialProfileRepository profileRepository;
    private final PpiTableRepository ppiRepository;
    private final OutcomeSurveyRepository surveyRepository;
    private final ClimateTagRepository tagRepository;
    private final ClimateRuleRepository ruleRepository;
    private final SocialReportRepository reportRepository;
    private final SocialSettingsRepository settingsRepository;
    private final Notifier notifier;
    private final TenantService tenantService;
    @PersistenceContext
    private EntityManager entityManager;

    public record Band(int from, int to, BigDecimal likelihood) {
    }

    public record PpiRequest(String version, String povertyLine, List<Band> bands) {
    }

    public record ProfileRequest(UUID customerId, SocialProfile.Stage stage, Integer ppiScore, SocialProfile.Location location, Boolean firstTimeBorrower,
                                 String businessType, Integer householdSize) {
    }

    public record SurveyRequest(UUID customerId, UUID loanId, String channel, OutcomeSurvey.Growth businessGrowth, Boolean assetsAcquired, Boolean childrenInSchool,
                                Integer satisfaction, String comments) {
    }

    public record InviteRequest(List<UUID> customerIds, Integer closedWithinDays) {
    }

    public record TagRequest(Boolean green, ClimateTag.Exposure exposure, String reason) {
    }

    public record RuleRequest(ClimateRule.Kind kind, String match, Boolean green, ClimateTag.Exposure exposure, String reason) {
    }

    public record SettingsRequest(Integer youthAgeLimit, Map<String, String> indicatorCodes) {
    }

    public record Export(String fileName, String contentType, byte[] content) {
    }

    // ---------------------------------------------------------------- profiles

    @Transactional
    public PpiTable setPpiTable(PpiRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || blank(r.version()) || blank(r.povertyLine()) || r.bands() == null || r.bands().isEmpty()) {
            throw new AfriException("Give the PPI version, the poverty line and the score bands", ResponseEnum.VALIDATION_ERROR);
        }
        List<Band> bands = r.bands().stream().sorted(Comparator.comparingInt(Band::from)).toList();
        int next = 0;
        for (Band b : bands) {
            if (b.from() != next || b.to() < b.from() || b.likelihood() == null || b.likelihood().signum() < 0 || b.likelihood().compareTo(HUNDRED) > 0) {
                throw new AfriException("Bands must run from 0 to 100 without gaps, each with a likelihood of 0 to 100%", ResponseEnum.VALIDATION_ERROR);
            }
            next = b.to() + 1;
        }
        if (next != 101) throw new AfriException("Bands must run from 0 to 100 without gaps, each with a likelihood of 0 to 100%", ResponseEnum.VALIDATION_ERROR);
        PpiTable t = ppiRepository.findByTenantId(tenantId).orElseGet(PpiTable::new);
        t.setTenantId(tenantId);
        t.setVersion(r.version().trim());
        t.setPovertyLine(r.povertyLine().trim());
        t.setBands(JSON.writeValueAsString(bands));
        return ppiRepository.save(t);
    }

    @Transactional
    public SocialProfile capture(ProfileRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.customerId() == null || r.stage() == null || r.location() == null || r.firstTimeBorrower() == null) {
            throw new AfriException("Give the customer, the stage, the location and whether they borrow for the first time", ResponseEnum.VALIDATION_ERROR);
        }
        Customer c = customer(tenantId, r.customerId());
        SocialProfile p = new SocialProfile();
        p.setTenantId(tenantId);
        p.setCustomerId(c.getId());
        p.setStage(r.stage());
        p.setCapturedOn(LocalDate.now());
        if (r.ppiScore() != null) {
            if (r.ppiScore() < 0 || r.ppiScore() > 100) throw new AfriException("A PPI score is 0 to 100", ResponseEnum.VALIDATION_ERROR);
            PpiTable t = ppiRepository.findByTenantId(tenantId).orElseThrow(() -> new AfriException("Enter the PPI lookup table first", ResponseEnum.VALIDATION_ERROR));
            p.setPpiScore(r.ppiScore());
            p.setPpiVersion(t.getVersion());
            p.setPovertyLikelihood(likelihood(t, r.ppiScore()));
        }
        p.setLocation(r.location());
        p.setFirstTimeBorrower(r.firstTimeBorrower());
        p.setBusinessType(blank(r.businessType()) ? null : r.businessType().trim());
        p.setHouseholdSize(r.householdSize());
        p.setGender(c.getGender() == null ? null : c.getGender().name());
        p.setYouth(youth(c, LocalDate.now(), settings(tenantId).getYouthAgeLimit()));
        p.setCreatedBy(ctx.userId());
        return profileRepository.save(p);
    }

    @Transactional(readOnly = true)
    public List<SocialProfile> profiles(UUID customerId, AuthContext ctx) {
        return profileRepository.findByTenantIdAndCustomerIdOrderByCapturedOnDesc(requireTenant(ctx), customerId);
    }

    static BigDecimal likelihood(PpiTable t, int score) {
        List<Band> bands = JSON.readValue(t.getBands(), JSON.getTypeFactory().constructCollectionType(List.class, Band.class));
        return bands.stream().filter(b -> score >= b.from() && score <= b.to()).map(Band::likelihood).findFirst().orElseThrow();
    }

    // ---------------------------------------------------------------- outcome surveys

    @Transactional
    public OutcomeSurvey survey(SurveyRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return saveSurvey(tenantId, r, r == null || blank(r.channel()) ? "BRANCH" : r.channel().trim().toUpperCase(Locale.ROOT), ctx.userId());
    }

    /** Answered by the customer in the app or by USSD. */
    @Transactional
    public OutcomeSurvey selfSurvey(UUID tenantId, UUID customerId, SurveyRequest r, String channel) {
        if (r == null) throw new AfriException("Give your answers", ResponseEnum.VALIDATION_ERROR);
        return saveSurvey(tenantId, new SurveyRequest(customerId, r.loanId(), channel, r.businessGrowth(), r.assetsAcquired(), r.childrenInSchool(), r.satisfaction(),
                r.comments()), channel, null);
    }

    private OutcomeSurvey saveSurvey(UUID tenantId, SurveyRequest r, String channel, UUID actorId) {
        if (r == null || r.customerId() == null || r.businessGrowth() == null || r.assetsAcquired() == null || r.satisfaction() == null) {
            throw new AfriException("Answer: business growth, assets acquired, satisfaction (1 to 5)", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.satisfaction() < 1 || r.satisfaction() > 5) throw new AfriException("Satisfaction is 1 to 5", ResponseEnum.VALIDATION_ERROR);
        customer(tenantId, r.customerId());
        Integer cycle = null;
        if (r.loanId() != null) {
            cycle = entityManager.createQuery("select l.loanCycle from Loan l where l.id = :id and l.tenantId = :t and l.customerId = :c", Integer.class)
                    .setParameter("id", r.loanId()).setParameter("t", tenantId).setParameter("c", r.customerId()).getResultStream().findFirst()
                    .orElseThrow(() -> new AfriException("Not this customer's loan", ResponseEnum.VALIDATION_ERROR));
        }
        OutcomeSurvey s = new OutcomeSurvey();
        s.setTenantId(tenantId);
        s.setCustomerId(r.customerId());
        s.setLoanId(r.loanId());
        s.setLoanCycle(cycle);
        s.setChannel(channel);
        s.setBusinessGrowth(r.businessGrowth());
        s.setAssetsAcquired(r.assetsAcquired());
        s.setChildrenInSchool(r.childrenInSchool());
        s.setSatisfaction(r.satisfaction());
        s.setComments(blank(r.comments()) ? null : r.comments().trim().substring(0, Math.min(500, r.comments().trim().length())));
        s.setAnsweredOn(LocalDate.now());
        s.setCreatedBy(actorId);
        return surveyRepository.save(s);
    }

    /** SMS invitations: to the customers named, or to those whose loan closed in the last days. */
    @Transactional
    public Map<String, Object> invite(InviteRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Map<UUID, Integer> targets = new LinkedHashMap<>();
        if (r != null && r.customerIds() != null) r.customerIds().forEach(id -> targets.put(id, null));
        if (r != null && r.closedWithinDays() != null) {
            entityManager.createQuery("select l.customerId, l.loanCycle from Loan l where l.tenantId = :t and l.status = tz.com.microfinace.loans.entities.LoanStatus.CLOSED "
                            + "and l.closedOn >= :s", Object[].class).setParameter("t", tenantId).setParameter("s", LocalDate.now().minusDays(r.closedWithinDays()))
                    .getResultList().forEach(x -> targets.put((UUID) x[0], (Integer) x[1]));
        }
        if (targets.isEmpty()) throw new AfriException("Name the customers, or give closedWithinDays", ResponseEnum.VALIDATION_ERROR);
        int sent = 0;
        String quarter = quarterOf(LocalDate.now());
        for (Map.Entry<UUID, Integer> e : targets.entrySet()) {
            if (notifier.notify(tenantId, e.getKey(), NotificationEvent.CLIENT_SURVEY, "SURVEY:" + e.getKey() + ":" + quarter,
                    Map.of("cycle", e.getValue() == null ? "-" : String.valueOf(e.getValue()))).isPresent()) sent++;
        }
        return Map.of("customers", targets.size(), "sent", sent);
    }

    // ---------------------------------------------------------------- climate tags

    @Transactional
    public ClimateTag tag(ClimateTag.SubjectType type, UUID subjectId, TagRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.green() == null || r.exposure() == null || blank(r.reason())) throw new AfriException("Give green, the exposure and the reason", ResponseEnum.VALIDATION_ERROR);
        String entity = type == ClimateTag.SubjectType.PRODUCT ? "Product" : "Loan";
        if (entityManager.createQuery("select count(x) from " + entity + " x where x.id = :id and x.tenantId = :t", Long.class).setParameter("id", subjectId)
                .setParameter("t", tenantId).getSingleResult() == 0) throw new AfriException(entity + " not found", ResponseEnum.NOT_FOUND);
        ClimateTag t = tagRepository.findByTenantIdAndSubjectTypeAndSubjectId(tenantId, type, subjectId).orElseGet(ClimateTag::new);
        t.setTenantId(tenantId);
        t.setSubjectType(type);
        t.setSubjectId(subjectId);
        t.setGreen(r.green());
        t.setExposure(r.exposure());
        t.setBasis(ClimateTag.Basis.MANUAL);
        t.setReason(r.reason().trim());
        t.setCreatedBy(ctx.userId());
        return tagRepository.save(t);
    }

    @Transactional
    public ClimateRule addRule(RuleRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.kind() == null || blank(r.match()) || r.green() == null || r.exposure() == null || blank(r.reason())) {
            throw new AfriException("Give the kind (SECTOR or REGION), what it matches, green, the exposure and the reason", ResponseEnum.VALIDATION_ERROR);
        }
        ClimateRule x = new ClimateRule();
        x.setTenantId(tenantId);
        x.setKind(r.kind());
        x.setMatch(r.match().trim());
        x.setGreen(r.green());
        x.setExposure(r.exposure());
        x.setReason(r.reason().trim());
        x.setCreatedBy(ctx.userId());
        return ruleRepository.save(x);
    }

    @Transactional
    public ClimateRule endRule(UUID id, AuthContext ctx) {
        ClimateRule x = ruleRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Rule not found", ResponseEnum.NOT_FOUND));
        x.setActive(false);
        return ruleRepository.save(x);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> climateSetup(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return Map.of("rules", ruleRepository.findByTenantIdAndActiveTrue(tenantId), "productTags", tagRepository.findByTenantIdAndSubjectType(tenantId, ClimateTag.SubjectType.PRODUCT));
    }

    /** Tags the active loans not tagged by hand: the product's tag, sector rules on the purpose and business type, region rules on the branch. */
    @Transactional
    public Map<String, Object> runTagging(AuthContext ctx) {
        return runTagging(requireTenant(ctx));
    }

    @Transactional
    public Map<String, Object> runTagging(UUID tenantId) {
        List<ClimateRule> rules = ruleRepository.findByTenantIdAndActiveTrue(tenantId);
        Map<UUID, ClimateTag> products = tagRepository.findByTenantIdAndSubjectType(tenantId, ClimateTag.SubjectType.PRODUCT).stream()
                .collect(Collectors.toMap(ClimateTag::getSubjectId, t -> t));
        Map<UUID, ClimateTag> loans = tagRepository.findByTenantIdAndSubjectType(tenantId, ClimateTag.SubjectType.LOAN).stream()
                .collect(Collectors.toMap(ClimateTag::getSubjectId, t -> t));
        Map<UUID, String> region = new HashMap<>();
        entityManager.createQuery("select o.id, o.region from OrgUnit o where o.tenantId = :t", Object[].class).setParameter("t", tenantId).getResultList()
                .forEach(x -> region.put((UUID) x[0], x[1] == null ? "" : (String) x[1]));
        int green = 0, exposed = 0, tagged = 0;
        for (Object[] l : entityManager.createQuery("select l.id, l.productId, l.branchId, l.customerId, a.purpose from Loan l left join LoanApplication a on a.id = l.applicationId "
                + "where l.tenantId = :t and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE", Object[].class).setParameter("t", tenantId).getResultList()) {
            UUID loanId = (UUID) l[0];
            ClimateTag existing = loans.get(loanId);
            if (existing != null && existing.getBasis() == ClimateTag.Basis.MANUAL) continue;
            boolean g = false;
            ClimateTag.Exposure e = ClimateTag.Exposure.NONE;
            List<String> why = new ArrayList<>();
            ClimateTag p = products.get((UUID) l[1]);
            if (p != null) {
                g = p.isGreen();
                e = p.getExposure();
                why.add("product: " + p.getReason());
            }
            String text = (String.valueOf(l[4]) + " " + profileBusiness(tenantId, (UUID) l[3])).toLowerCase(Locale.ROOT);
            String reg = region.getOrDefault((UUID) l[2], "");
            for (ClimateRule r : rules) {
                boolean hit = r.getKind() == ClimateRule.Kind.SECTOR ? text.contains(r.getMatch().toLowerCase(Locale.ROOT)) : reg.equalsIgnoreCase(r.getMatch());
                if (!hit) continue;
                g |= r.isGreen();
                if (r.getExposure().ordinal() > e.ordinal()) e = r.getExposure();
                why.add(r.getKind().name().toLowerCase(Locale.ROOT) + " '" + r.getMatch() + "': " + r.getReason());
            }
            if (!g && e == ClimateTag.Exposure.NONE && existing == null) continue;
            ClimateTag t = existing != null ? existing : new ClimateTag();
            t.setTenantId(tenantId);
            t.setSubjectType(ClimateTag.SubjectType.LOAN);
            t.setSubjectId(loanId);
            t.setGreen(g);
            t.setExposure(e);
            t.setBasis(ClimateTag.Basis.AUTO);
            t.setReason(why.isEmpty() ? "no rule applies any more" : String.join("; ", why).substring(0, Math.min(500, String.join("; ", why).length())));
            tagRepository.save(t);
            tagged++;
            if (g) green++;
            if (e.ordinal() >= ClimateTag.Exposure.MEDIUM.ordinal()) exposed++;
        }
        return Map.of("loansTagged", tagged, "green", green, "climateExposed", exposed);
    }

    private String profileBusiness(UUID tenantId, UUID customerId) {
        return profileRepository.findByTenantIdAndCustomerIdOrderByCapturedOnDesc(tenantId, customerId).stream().map(SocialProfile::getBusinessType)
                .filter(Objects::nonNull).findFirst().orElse("");
    }

    // ---------------------------------------------------------------- the quarterly report

    @Transactional
    public SocialReport report(String period, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        String q = period == null || period.isBlank() ? quarterOf(LocalDate.now()) : period.trim().toUpperCase(Locale.ROOT);
        if (!q.matches("\\d{4}-Q[1-4]")) throw new AfriException("Give the quarter as 2026-Q4", ResponseEnum.VALIDATION_ERROR);
        LocalDate from = YearMonth.of(Integer.parseInt(q.substring(0, 4)), Integer.parseInt(q.substring(6)) * 3 - 2).atDay(1), to = from.plusMonths(3).minusDays(1);
        if (from.isAfter(LocalDate.now())) throw new AfriException("The quarter has not started", ResponseEnum.VALIDATION_ERROR);
        runTagging(tenantId);
        Map<String, Object> data = compute(tenantId, from, to.isAfter(LocalDate.now()) ? LocalDate.now() : to);
        List<SocialReport> versions = reportRepository.findByTenantIdAndPeriodOrderByVersionDesc(tenantId, q);
        versions.stream().filter(v -> v.getStatus() == SocialReport.Status.DRAFT).forEach(v -> {
            v.setStatus(SocialReport.Status.SUPERSEDED);
            reportRepository.save(v);
        });
        SocialReport r = new SocialReport();
        r.setTenantId(tenantId);
        r.setPeriod(q);
        r.setVersion(versions.stream().mapToInt(SocialReport::getVersion).max().orElse(0) + 1);
        r.setData(JSON.writeValueAsString(data));
        r.setPreparedBy(ctx.userId());
        r.setCreatedBy(ctx.userId());
        return reportRepository.save(r);
    }

    /** The board reviews it with portfolio quality: minuted, by someone other than who prepared it. */
    @Transactional
    public SocialReport boardReview(UUID id, String minute, String comment, AuthContext ctx) {
        SocialReport r = reportRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Report not found", ResponseEnum.NOT_FOUND));
        if (r.getStatus() != SocialReport.Status.DRAFT) throw new AfriException("The report is " + r.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (blank(minute)) throw new AfriException("Give the board minute", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(r.getPreparedBy(), ctx.userId());
        r.setStatus(SocialReport.Status.BOARD_REVIEWED);
        r.setBoardMinute(minute.trim());
        r.setBoardComment(blank(comment) ? null : comment.trim());
        r.setReviewedBy(ctx.userId());
        r.setReviewedAt(LocalDateTime.now());
        return reportRepository.save(r);
    }

    @Transactional(readOnly = true)
    public List<SocialReport> reports(AuthContext ctx) {
        return reportRepository.findByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(UUID id, AuthContext ctx) {
        SocialReport r = reportRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Report not found", ResponseEnum.NOT_FOUND));
        return Map.of("report", r, "data", JSON.readValue(r.getData(), Map.class));
    }

    /** CSV (metric, value, the institution's framework code), XML or PDF. */
    @Transactional(readOnly = true)
    public Export export(UUID id, String format, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        SocialReport r = reportRepository.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new AfriException("Report not found", ResponseEnum.NOT_FOUND));
        Map<String, Object> data = JSON.readValue(r.getData(), Map.class);
        Map<String, String> codes = codes(tenantId);
        String base = "social-performance_" + r.getPeriod() + "_v" + r.getVersion();
        String f = format == null ? "CSV" : format.toUpperCase(Locale.ROOT);
        switch (f) {
            case "CSV" -> {
                StringBuilder b = new StringBuilder("section,metric,value,code\n");
                data.forEach((section, v) -> ((Map<?, ?>) v).forEach((k, val) -> b.append(section).append(',').append(k).append(',').append(csv(val)).append(',')
                        .append(codes.getOrDefault(String.valueOf(k), "")).append('\n')));
                return new Export(base + ".csv", "text/csv", b.toString().getBytes(StandardCharsets.UTF_8));
            }
            case "XML" -> {
                StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<SocialPerformanceReport period=\"" + r.getPeriod() + "\" version=\"" + r.getVersion()
                        + "\" status=\"" + r.getStatus() + "\">\n");
                data.forEach((section, v) -> {
                    b.append("  <Section name=\"").append(section).append("\">\n");
                    ((Map<?, ?>) v).forEach((k, val) -> b.append("    <Metric name=\"").append(k).append("\"").append(codes.containsKey(String.valueOf(k))
                            ? " code=\"" + esc(codes.get(String.valueOf(k))) + "\"" : "").append(">").append(esc(String.valueOf(val))).append("</Metric>\n"));
                    b.append("  </Section>\n");
                });
                return new Export(base + ".xml", "application/xml", b.append("</SocialPerformanceReport>\n").toString().getBytes(StandardCharsets.UTF_8));
            }
            case "PDF" -> {
                List<OfferPdf.ReportTable> tables = new ArrayList<>();
                data.forEach((section, v) -> {
                    List<List<String>> rows = new ArrayList<>();
                    ((Map<?, ?>) v).forEach((k, val) -> rows.add(List.of(String.valueOf(k), String.valueOf(val))));
                    tables.add(new OfferPdf.ReportTable(String.valueOf(section), List.of(), rows));
                });
                String name = tenantService.getTenant(tenantId).getLegalName();
                return new Export(base + ".pdf", "application/pdf", OfferPdf.report(name, "Social performance and client protection, " + r.getPeriod(),
                        List.of("Version " + r.getVersion() + ", " + r.getStatus() + (r.getBoardMinute() == null ? "" : ", board minute " + r.getBoardMinute())), tables));
            }
            default -> throw new AfriException("Format CSV, XML or PDF", ResponseEnum.VALIDATION_ERROR);
        }
    }

    Map<String, Object> compute(UUID tenantId, LocalDate from, LocalDate to) {
        SocialSettings settings = settings(tenantId);
        LocalDateTime f = from.atStartOfDay(), e = to.plusDays(1).atStartOfDay();
        // outreach: the active borrowers and their latest profile
        Map<UUID, BigDecimal> outstanding = new HashMap<>();
        entityManager.createQuery("select l.customerId, l.id, coalesce(sum(i.principalDue - i.principalPaid), 0) from Loan l, LoanInstalment i where i.loanId = l.id "
                        + "and l.tenantId = :t and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE group by l.customerId, l.id", Object[].class)
                .setParameter("t", tenantId).getResultList().forEach(x -> outstanding.merge((UUID) x[0], (BigDecimal) x[2], BigDecimal::add));
        Set<UUID> borrowers = outstanding.keySet();
        Map<UUID, Customer> customers = new HashMap<>();
        Map<UUID, SocialProfile> profiles = new HashMap<>();
        if (!borrowers.isEmpty()) {
            for (List<UUID> chunk : chunks(borrowers)) {
                entityManager.createQuery("select c from Customer c where c.tenantId = :t and c.id in :ids", Customer.class).setParameter("t", tenantId).setParameter("ids", chunk)
                        .getResultList().forEach(c -> customers.put(c.getId(), c));
                entityManager.createQuery("select p from SocialProfile p where p.tenantId = :t and p.customerId in :ids and p.capturedOn <= :d order by p.capturedOn", SocialProfile.class)
                        .setParameter("t", tenantId).setParameter("ids", chunk).setParameter("d", to).getResultList().forEach(p -> profiles.put(p.getCustomerId(), p));
            }
        }
        int n = borrowers.size();
        long women = customers.values().stream().filter(c -> c.getGender() != null && c.getGender().name().equals("FEMALE")).count();
        long youth = customers.values().stream().filter(c -> youth(c, to, settings.getYouthAgeLimit())).count();
        long rural = profiles.values().stream().filter(p -> p.getLocation() == SocialProfile.Location.RURAL).count();
        long first = profiles.values().stream().filter(SocialProfile::isFirstTimeBorrower).count();
        List<BigDecimal> likely = profiles.values().stream().map(SocialProfile::getPovertyLikelihood).filter(Objects::nonNull).toList();
        Map<String, Object> outreach = new LinkedHashMap<>();
        outreach.put("activeBorrowers", n);
        outreach.put("womenPercent", pct(women, n));
        outreach.put("youthPercent", pct(youth, n));
        outreach.put("profiledPercent", pct(profiles.size(), n));
        outreach.put("ruralPercentOfProfiled", pct(rural, profiles.size()));
        outreach.put("firstTimeBorrowersPercentOfProfiled", pct(first, profiles.size()));
        outreach.put("averagePovertyLikelihoodPercent", likely.isEmpty() ? null : likely.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(likely.size()), 2, RoundingMode.HALF_UP));
        outreach.put("estimatedClientsBelowPovertyLine", likely.stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(HUNDRED, 0, RoundingMode.HALF_UP));
        outreach.put("povertyLine", ppiRepository.findByTenantId(tenantId).map(t -> t.getPovertyLine() + " (" + t.getVersion() + ")").orElse("no PPI table"));
        // outcomes
        List<OutcomeSurvey> surveys = surveyRepository.findByTenantIdAndAnsweredOnBetween(tenantId, from, to);
        Map<String, Object> outcomes = new LinkedHashMap<>();
        outcomes.put("surveyResponses", surveys.size());
        outcomes.put("averageSatisfaction", surveys.isEmpty() ? null : BigDecimal.valueOf(surveys.stream().mapToInt(OutcomeSurvey::getSatisfaction).average().orElse(0))
                .setScale(2, RoundingMode.HALF_UP));
        outcomes.put("businessGrewPercent", pct(surveys.stream().filter(s -> s.getBusinessGrowth() == OutcomeSurvey.Growth.GREW).count(), surveys.size()));
        outcomes.put("businessDeclinedPercent", pct(surveys.stream().filter(s -> s.getBusinessGrowth() == OutcomeSurvey.Growth.DECLINED).count(), surveys.size()));
        outcomes.put("assetsAcquiredPercent", pct(surveys.stream().filter(OutcomeSurvey::isAssetsAcquired).count(), surveys.size()));
        long savers = borrowers.isEmpty() ? 0 : chunks(borrowers).stream().mapToLong(chunk -> entityManager.createQuery("select count(distinct s.customerId) from SavingsAccount s "
                + "where s.tenantId = :t and s.customerId in :ids and s.ledgerBalance > 0", Long.class).setParameter("t", tenantId).setParameter("ids", chunk).getSingleResult()).sum();
        outcomes.put("borrowersWithSavingsPercent", pct(savers, n));
        // portfolio quality alongside
        BigDecimal total = outstanding.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal par30 = entityManager.createQuery("select coalesce(sum(i.principalDue - i.principalPaid), 0) from Loan l, LoanInstalment i where i.loanId = l.id and l.tenantId = :t "
                + "and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE and l.dpd >= 30", BigDecimal.class).setParameter("t", tenantId).getSingleResult();
        Map<String, Object> portfolio = new LinkedHashMap<>();
        portfolio.put("outstanding", total);
        portfolio.put("par30Percent", pct(par30, total));
        // climate
        Map<UUID, ClimateTag> tags = tagRepository.findByTenantIdAndSubjectType(tenantId, ClimateTag.SubjectType.LOAN).stream().collect(Collectors.toMap(ClimateTag::getSubjectId, t -> t));
        BigDecimal greenAmt = BigDecimal.ZERO, exposedAmt = BigDecimal.ZERO;
        for (Object[] x : entityManager.createQuery("select l.id, coalesce(sum(i.principalDue - i.principalPaid), 0) from Loan l, LoanInstalment i where i.loanId = l.id and l.tenantId = :t "
                + "and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE group by l.id", Object[].class).setParameter("t", tenantId).getResultList()) {
            ClimateTag t = tags.get((UUID) x[0]);
            if (t == null) continue;
            if (t.isGreen()) greenAmt = greenAmt.add((BigDecimal) x[1]);
            if (t.getExposure().ordinal() >= ClimateTag.Exposure.MEDIUM.ordinal()) exposedAmt = exposedAmt.add((BigDecimal) x[1]);
        }
        Map<String, Object> climate = new LinkedHashMap<>();
        climate.put("greenOutstanding", greenAmt);
        climate.put("greenPercent", pct(greenAmt, total));
        climate.put("climateExposedOutstanding", exposedAmt);
        climate.put("climateExposedPercent", pct(exposedAmt, total));
        // client protection
        List<Object[]> complaints = entityManager.createQuery("select c.status, c.category, c.dueAt, c.resolvedAt from Complaint c where c.tenantId = :t and c.createdAt >= :f and c.createdAt < :e",
                Object[].class).setParameter("t", tenantId).setParameter("f", f).setParameter("e", e).getResultList();
        long resolved = complaints.stream().filter(c -> c[3] != null).count();
        long inTime = complaints.stream().filter(c -> c[3] != null && (c[2] == null || !((LocalDateTime) c[3]).isAfter((LocalDateTime) c[2]))).count();
        long collectionComplaints = complaints.stream().filter(c -> c[1] != null && String.valueOf(c[1]).toUpperCase(Locale.ROOT).contains("COLLECT")).count();
        Map<String, Object> protection = new LinkedHashMap<>();
        protection.put("complaintsReceived", complaints.size());
        protection.put("complaintsResolved", resolved);
        protection.put("complaintsResolvedInTimePercent", pct(inTime, resolved));
        protection.put("coolingOffCancellations", entityManager.createQuery("select count(l) from Loan l where l.tenantId = :t and l.closeReason = "
                + "tz.com.microfinace.loans.entities.CloseReason.CANCELLED_COOLING_OFF and l.closedOn between :f and :e", Long.class)
                .setParameter("t", tenantId).setParameter("f", from).setParameter("e", to).getSingleResult());
        protection.put("overIndebtednessStops", entityManager.createQuery("select count(distinct d.applicationId) from DebtCheck d where d.tenantId = :t and d.stopped = true "
                + "and d.createdAt >= :f and d.createdAt < :e", Long.class).setParameter("t", tenantId).setParameter("f", f).setParameter("e", e).getSingleResult());
        protection.put("collectionConductBreaches", collectionComplaints + outsideContactHours(tenantId, f, e));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", Map.of("from", from.toString(), "to", to.toString(), "note", "borrowers and portfolio are as at the report date; flows are for the period"));
        out.put("outreach", outreach);
        out.put("outcomes", outcomes);
        out.put("portfolioQuality", portfolio);
        out.put("climate", climate);
        out.put("clientProtection", protection);
        return out;
    }

    /** Calls and visits logged outside the institution's contact hours (they should be refused at entry; any that exist are breaches). */
    private long outsideContactHours(UUID tenantId, LocalDateTime f, LocalDateTime e) {
        Object[] hours = entityManager.createQuery("select s.contactFromHour, s.contactToHour from CollectionSettings s where s.tenantId = :t", Object[].class)
                .setParameter("t", tenantId).getResultStream().findFirst().orElse(null);
        if (hours == null) return 0;
        int from = (Integer) hours[0], to = (Integer) hours[1];
        return entityManager.createQuery("select a.at from CollectionAction a where a.tenantId = :t and a.at >= :f and a.at < :e and a.type in "
                        + "(tz.com.microfinace.delinquency.entities.CollectionAction.Type.CALL, tz.com.microfinace.delinquency.entities.CollectionAction.Type.VISIT)", LocalDateTime.class)
                .setParameter("t", tenantId).setParameter("f", f).setParameter("e", e).getResultList().stream().filter(t -> t.getHour() < from || t.getHour() >= to).count();
    }

    // ---------------------------------------------------------------- settings

    @Transactional(readOnly = true)
    public SocialSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            SocialSettings s = new SocialSettings();
            s.setTenantId(tenantId);
            return s;
        });
    }

    @Transactional
    public SocialSettings updateSettings(SettingsRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        SocialSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            SocialSettings x = new SocialSettings();
            x.setTenantId(tenantId);
            return x;
        });
        if (r == null) throw new AfriException("Give the settings", ResponseEnum.VALIDATION_ERROR);
        if (r.youthAgeLimit() != null) {
            if (r.youthAgeLimit() < 18 || r.youthAgeLimit() > 40) throw new AfriException("Youth age limit 18 to 40", ResponseEnum.VALIDATION_ERROR);
            s.setYouthAgeLimit(r.youthAgeLimit());
        }
        if (r.indicatorCodes() != null) s.setIndicatorCodes(JSON.writeValueAsString(r.indicatorCodes()));
        return settingsRepository.save(s);
    }

    private Map<String, String> codes(UUID tenantId) {
        String c = settings(tenantId).getIndicatorCodes();
        return c == null ? Map.of() : JSON.readValue(c, Map.class);
    }

    // ---------------------------------------------------------------- helpers

    private Customer customer(UUID tenantId, UUID id) {
        return entityManager.createQuery("select c from Customer c where c.tenantId = :t and c.id = :id", Customer.class).setParameter("t", tenantId).setParameter("id", id)
                .getResultStream().findFirst().orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
    }

    static boolean youth(Customer c, LocalDate on, int limit) {
        LocalDate dob = c.getDateOfBirth();
        return dob != null && Period.between(dob, on).getYears() < limit;
    }

    static String quarterOf(LocalDate d) {
        return d.getYear() + "-Q" + ((d.getMonthValue() - 1) / 3 + 1);
    }

    static BigDecimal pct(long part, long whole) {
        return whole == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(part * 100.0 / whole).setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal pct(BigDecimal part, BigDecimal whole) {
        return whole.signum() == 0 ? BigDecimal.ZERO : part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
    }

    private static List<List<UUID>> chunks(Collection<UUID> ids) {
        List<UUID> all = new ArrayList<>(ids);
        List<List<UUID>> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i += 1000) out.add(all.subList(i, Math.min(all.size(), i + 1000)));
        return out;
    }

    private static String csv(Object v) {
        String s = String.valueOf(v);
        return s.contains(",") || s.contains("\"") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
