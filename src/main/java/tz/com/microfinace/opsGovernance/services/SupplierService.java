package tz.com.microfinace.opsGovernance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.integration.entities.ProviderRoute;
import tz.com.microfinace.integration.repositories.ProviderRouteRepository;
import tz.com.microfinace.integration.services.ProviderRouter;
import tz.com.microfinace.opsGovernance.entities.*;
import tz.com.microfinace.opsGovernance.repositories.*;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * ICT third-party management (BP-76): the supplier register; due diligence before a contract (by someone other than
 * who proposed the supplier); contracts with the mandatory clauses (service levels, audit rights, incident
 * notification, data location, termination assistance) before a critical or important supplier goes live; yearly review
 * of critical suppliers with certificates and pen-test summaries; exit plans tested by switching to the secondary
 * provider; the register exported for each institution's regulator.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupplierService {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    static final Set<SupplierContract.Clause> MANDATORY = EnumSet.of(SupplierContract.Clause.SERVICE_LEVELS, SupplierContract.Clause.AUDIT_RIGHTS,
            SupplierContract.Clause.INCIDENT_NOTIFICATION, SupplierContract.Clause.DATA_LOCATION, SupplierContract.Clause.TERMINATION_ASSISTANCE);

    private final SupplierRepository supplierRepository;
    private final SupplierAssessmentRepository assessmentRepository;
    private final SupplierContractRepository contractRepository;
    private final SupplierExitTestRepository exitTestRepository;
    private final ProviderRouter router;
    private final ProviderRouteRepository routeRepository;

    public record SupplierRequest(String name, Supplier.Category category, String services, String dataAccessed, String dataLocation, String subProcessors,
                                  Supplier.Criticality criticality, String integrationKey, List<UUID> tenantIds, String contact, String exitPlan, UUID secondarySupplierId) {
    }

    public record Certificate(String name, UUID fileId, LocalDate expiresOn) {
    }

    public record AssessmentRequest(SupplierAssessment.Kind kind, List<Certificate> certificates, UUID penTestFileId, String financialHealth, Boolean dataLocationConfirmed,
                                    Boolean subProcessorsReviewed, String exitOptions, String findings, SupplierAssessment.Outcome outcome, String conditions) {
    }

    public record ContractRequest(String reference, LocalDate startsOn, LocalDate endsOn, Set<SupplierContract.Clause> clauses, Integer incidentNotificationHours,
                                  String serviceLevel, UUID fileId) {
    }

    public record ExitTestRequest(String scenario, String lessons, Boolean passed) {
    }

    public record SupplierView(Supplier supplier, List<SupplierAssessment> assessments, List<SupplierContract> contracts, List<SupplierExitTest> exitTests,
                               List<ProviderRoute> routes, List<String> gaps) {
    }

    // ---------------------------------------------------------------- the register

    @Transactional
    public Supplier propose(SupplierRequest r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        if (r == null || blank(r.name()) || r.category() == null || blank(r.services()) || blank(r.dataAccessed()) || blank(r.dataLocation()) || r.criticality() == null) {
            throw new AfriException("Give the name, category, services, data accessed, data location and criticality", ResponseEnum.VALIDATION_ERROR);
        }
        if (supplierRepository.existsByNameIgnoreCase(r.name().trim())) throw new AfriException(r.name() + " is already in the register", ResponseEnum.VALIDATION_ERROR);
        if (r.criticality() == Supplier.Criticality.CRITICAL && blank(r.exitPlan())) throw new AfriException("A critical supplier needs an exit plan", ResponseEnum.VALIDATION_ERROR);
        Supplier s = new Supplier();
        apply(s, r);
        s.setCreatedBy(ctx.userId());
        return supplierRepository.save(s);
    }

    @Transactional
    public Supplier update(UUID id, SupplierRequest r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Supplier s = find(id);
        if (r == null) throw new AfriException("Give the changes", ResponseEnum.VALIDATION_ERROR);
        apply(s, new SupplierRequest(s.getName(), r.category() != null ? r.category() : s.getCategory(), blank(r.services()) ? s.getServices() : r.services(),
                blank(r.dataAccessed()) ? s.getDataAccessed() : r.dataAccessed(), blank(r.dataLocation()) ? s.getDataLocation() : r.dataLocation(),
                r.subProcessors() != null ? r.subProcessors() : s.getSubProcessors(), r.criticality() != null ? r.criticality() : s.getCriticality(),
                r.integrationKey() != null ? r.integrationKey() : s.getIntegrationKey(), r.tenantIds() != null ? r.tenantIds() : scope(s),
                r.contact() != null ? r.contact() : s.getContact(), r.exitPlan() != null ? r.exitPlan() : s.getExitPlan(),
                r.secondarySupplierId() != null ? r.secondarySupplierId() : s.getSecondarySupplierId()));
        log.info("Supplier {} changed by {}", s.getName(), ctx.userId());
        return supplierRepository.save(s);
    }

    private void apply(Supplier s, SupplierRequest r) {
        s.setName(r.name().trim());
        s.setCategory(r.category());
        s.setServices(r.services().trim());
        s.setDataAccessed(r.dataAccessed().trim());
        s.setDataLocation(r.dataLocation().trim());
        s.setSubProcessors(blank(r.subProcessors()) ? null : r.subProcessors().trim());
        s.setCriticality(r.criticality());
        s.setIntegrationKey(blank(r.integrationKey()) ? null : r.integrationKey().trim());
        s.setTenantScope(r.tenantIds() == null || r.tenantIds().isEmpty() ? "ALL" : r.tenantIds().stream().map(UUID::toString).collect(Collectors.joining(",")));
        s.setContact(blank(r.contact()) ? null : r.contact().trim());
        s.setExitPlan(blank(r.exitPlan()) ? null : r.exitPlan().trim());
        s.setSecondarySupplierId(r.secondarySupplierId());
    }

    @Transactional(readOnly = true)
    public List<SupplierView> register(AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        return supplierRepository.findAllByOrderByNameAsc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public SupplierView get(UUID id, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        return view(find(id));
    }

    // ---------------------------------------------------------------- due diligence and reviews

    /** Due diligence by someone other than who proposed the supplier; a yearly review keeps a critical supplier current. */
    @Transactional
    public SupplierAssessment assess(UUID id, AssessmentRequest r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Supplier s = find(id);
        if (r == null || r.kind() == null || r.outcome() == null) throw new AfriException("Give the kind and the outcome", ResponseEnum.VALIDATION_ERROR);
        if (r.kind() == SupplierAssessment.Kind.DUE_DILIGENCE) {
            if (s.getStatus() != Supplier.Status.PROPOSED) throw new AfriException("Due diligence is before the contract; the supplier is " + s.getStatus(), ResponseEnum.VALIDATION_ERROR);
            AccessChangeRequest.requireDifferent(s.getCreatedBy(), ctx.userId());
        } else if (s.getStatus() != Supplier.Status.ACTIVE && s.getStatus() != Supplier.Status.APPROVED) {
            throw new AfriException("Reviews are of suppliers in use; this one is " + s.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        List<Certificate> certs = Optional.ofNullable(r.certificates()).orElse(List.of());
        boolean approving = r.outcome() != SupplierAssessment.Outcome.REJECTED;
        if (approving && s.getCriticality() == Supplier.Criticality.CRITICAL) {
            List<String> missing = new ArrayList<>();
            if (certs.stream().noneMatch(c -> c.fileId() != null && c.expiresOn() != null && c.expiresOn().isAfter(LocalDate.now()))) missing.add("a current security certificate");
            if (!Boolean.TRUE.equals(r.dataLocationConfirmed())) missing.add("the data location confirmed");
            if (!Boolean.TRUE.equals(r.subProcessorsReviewed())) missing.add("the sub-processors reviewed");
            if (blank(r.exitOptions())) missing.add("the exit options");
            if (r.kind() == SupplierAssessment.Kind.ANNUAL_REVIEW && r.penTestFileId() == null) missing.add("the pen-test summary");
            if (!missing.isEmpty()) throw new AfriException("A critical supplier is not approved without " + String.join(", ", missing), ResponseEnum.VALIDATION_ERROR);
        }
        if (r.outcome() == SupplierAssessment.Outcome.APPROVED_WITH_CONDITIONS && blank(r.conditions())) throw new AfriException("Give the conditions", ResponseEnum.VALIDATION_ERROR);
        SupplierAssessment a = new SupplierAssessment();
        a.setSupplierId(s.getId());
        a.setKind(r.kind());
        a.setCertificates(JSON.writeValueAsString(certs));
        a.setPenTestFileId(r.penTestFileId());
        a.setFinancialHealth(r.financialHealth());
        a.setDataLocationConfirmed(Boolean.TRUE.equals(r.dataLocationConfirmed()));
        a.setSubProcessorsReviewed(Boolean.TRUE.equals(r.subProcessorsReviewed()));
        a.setExitOptions(r.exitOptions());
        a.setFindings(r.findings());
        a.setOutcome(r.outcome());
        a.setConditions(r.conditions());
        a.setCreatedBy(ctx.userId());
        assessmentRepository.save(a);
        if (r.kind() == SupplierAssessment.Kind.DUE_DILIGENCE) s.setStatus(approving ? Supplier.Status.APPROVED : Supplier.Status.REJECTED);
        if (approving) {
            s.setLastReviewOn(LocalDate.now());
            s.setNextReviewOn(LocalDate.now().plusMonths(s.getCriticality() == Supplier.Criticality.CRITICAL ? 12 : 24));
        } else if (r.kind() == SupplierAssessment.Kind.ANNUAL_REVIEW) {
            s.setStatus(Supplier.Status.EXITING); // failed its review: carry out the exit plan
        }
        supplierRepository.save(s);
        return a;
    }

    /** A contract on file; an approved supplier goes live once the mandatory clauses are in it (for critical and important ones). */
    @Transactional
    public SupplierView contract(UUID id, ContractRequest r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Supplier s = find(id);
        if (r == null || blank(r.reference()) || r.startsOn() == null || r.clauses() == null) throw new AfriException("Give the reference, the start and the clauses", ResponseEnum.VALIDATION_ERROR);
        if (s.getStatus() != Supplier.Status.APPROVED && s.getStatus() != Supplier.Status.ACTIVE) {
            throw new AfriException("Contract after due diligence; the supplier is " + s.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        if (s.getCriticality() != Supplier.Criticality.STANDARD) {
            Set<SupplierContract.Clause> missing = EnumSet.copyOf(MANDATORY);
            missing.removeAll(r.clauses());
            if (!missing.isEmpty()) throw new AfriException("The contract lacks the mandatory clauses " + missing, ResponseEnum.VALIDATION_ERROR);
            if (r.incidentNotificationHours() == null || r.incidentNotificationHours() > 24) {
                throw new AfriException("Give the incident notification time (at most 24 hours for a " + s.getCriticality() + " supplier)", ResponseEnum.VALIDATION_ERROR);
            }
        }
        SupplierContract c = new SupplierContract();
        c.setSupplierId(s.getId());
        c.setReference(r.reference().trim());
        c.setStartsOn(r.startsOn());
        c.setEndsOn(r.endsOn());
        c.setClauses(r.clauses().stream().map(Enum::name).sorted().collect(Collectors.joining(",")));
        c.setIncidentNotificationHours(r.incidentNotificationHours());
        c.setServiceLevel(r.serviceLevel());
        c.setFileId(r.fileId());
        c.setCreatedBy(ctx.userId());
        contractRepository.save(c);
        s.setStatus(Supplier.Status.ACTIVE);
        supplierRepository.save(s);
        return view(s);
    }

    @Transactional
    public Supplier terminate(UUID id, String reason, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Supplier s = find(id);
        if (blank(reason)) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        boolean routed = routesOf(s).stream().anyMatch(rt -> s.getId().equals(rt.getPrimarySupplierId()) && rt.getActive() == ProviderRoute.Side.PRIMARY);
        if (routed) throw new AfriException("Integration traffic still goes to " + s.getName() + ": switch its route to the secondary first", ResponseEnum.VALIDATION_ERROR);
        s.setStatus(Supplier.Status.TERMINATED);
        log.info("Supplier {} terminated by {}: {}", s.getName(), ctx.userId(), reason.trim());
        return supplierRepository.save(s);
    }

    // ---------------------------------------------------------------- exit tests

    /**
     * Starts an exit test: where the supplier is behind a provider route, traffic is pinned to the secondary now; the
     * test ends with {@link #finishExitTest}.
     */
    @Transactional
    public SupplierExitTest startExitTest(UUID id, ExitTestRequest r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        Supplier s = find(id);
        if (r == null || blank(r.scenario())) throw new AfriException("Describe the scenario", ResponseEnum.VALIDATION_ERROR);
        if (exitTestRepository.findBySupplierIdOrderByStartedAtDesc(s.getId()).stream().anyMatch(t -> t.getStatus() == SupplierExitTest.Status.RUNNING)) {
            throw new AfriException("An exit test is already running", ResponseEnum.VALIDATION_ERROR);
        }
        SupplierExitTest t = new SupplierExitTest();
        t.setSupplierId(s.getId());
        t.setScenario(r.scenario().trim());
        t.setStartedAt(LocalDateTime.now());
        ProviderRoute route = routesOf(s).stream().filter(rt -> s.getId().equals(rt.getPrimarySupplierId())).findFirst().orElse(null);
        if (route != null) {
            t.setRouteId(route.getId());
            t.setSecondaryCallsBefore(route.getSecondaryCalls());
            t.setFailedCallsBefore(route.getFailedCalls());
            router.force(route.getId(), ProviderRoute.Side.SECONDARY, "exit test of " + s.getName() + ": " + r.scenario().trim(), ctx);
        }
        t.setCreatedBy(ctx.userId());
        return exitTestRepository.save(t);
    }

    /**
     * Ends the test and puts the route back on automatic. With a route it passes when the secondary served calls and none
     * failed; without one (a tabletop exercise) the team's verdict counts.
     */
    @Transactional
    public SupplierExitTest finishExitTest(UUID testId, ExitTestRequest r, AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        SupplierExitTest t = exitTestRepository.findById(testId).orElseThrow(() -> new AfriException("Exit test not found", ResponseEnum.NOT_FOUND));
        if (t.getStatus() != SupplierExitTest.Status.RUNNING) throw new AfriException("The test is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.lessons())) throw new AfriException("Record the lessons", ResponseEnum.VALIDATION_ERROR);
        t.setEndedAt(LocalDateTime.now());
        t.setMinutes(Duration.between(t.getStartedAt(), t.getEndedAt()).toMinutes());
        boolean passed;
        if (t.getRouteId() != null) {
            ProviderRoute route = routeRepository.findById(t.getRouteId()).orElseThrow();
            t.setCallsOnSecondary(route.getSecondaryCalls() - t.getSecondaryCallsBefore());
            t.setFailuresDuring(route.getFailedCalls() - t.getFailedCallsBefore());
            passed = t.getCallsOnSecondary() > 0 && t.getFailuresDuring() == 0;
            router.restoreAuto(route.getId(), "exit test finished", ctx);
        } else {
            if (r.passed() == null) throw new AfriException("Say whether the tabletop exercise passed", ResponseEnum.VALIDATION_ERROR);
            passed = r.passed();
        }
        t.setLessons(r.lessons().trim());
        t.setStatus(passed ? SupplierExitTest.Status.PASSED : SupplierExitTest.Status.FAILED);
        exitTestRepository.save(t);
        if (passed) {
            Supplier s = find(t.getSupplierId());
            s.setExitTestedOn(LocalDate.now());
            supplierRepository.save(s);
        }
        log.info("Exit test of supplier {} {}: {} call(s) on the secondary, {} failure(s)", t.getSupplierId(), t.getStatus(), t.getCallsOnSecondary(), t.getFailuresDuring());
        return t;
    }

    // ---------------------------------------------------------------- what is due, and the export for regulators

    /** Critical suppliers past their review, without an exit test in the last year, or without the contract clauses. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> due(AuthContext ctx) {
        IncidentService.requirePlatform(ctx);
        return supplierRepository.findAllByOrderByNameAsc().stream().map(this::view).filter(v -> !v.gaps().isEmpty())
                .map(v -> Map.<String, Object>of("supplier", v.supplier().getName(), "criticality", v.supplier().getCriticality(), "gaps", v.gaps())).toList();
    }

    /** For BP-77 control SUP-01 and SUP-02. */
    @Transactional(readOnly = true)
    public List<String> criticalGaps(boolean exitTests) {
        List<String> out = new ArrayList<>();
        for (Supplier s : supplierRepository.findAllByOrderByNameAsc()) {
            if (s.getCriticality() != Supplier.Criticality.CRITICAL || s.getStatus() != Supplier.Status.ACTIVE) continue;
            for (String g : gaps(s)) if (exitTests == g.startsWith("exit")) out.add(s.getName() + ": " + g);
        }
        return out;
    }

    /** The suppliers serving an institution, as its regulator asks for them (CSV or rows). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> registerFor(UUID tenantId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Supplier s : supplierRepository.findAllByOrderByNameAsc()) {
            if (s.getStatus() != Supplier.Status.ACTIVE && s.getStatus() != Supplier.Status.EXITING) continue;
            if (!"ALL".equals(s.getTenantScope()) && !Arrays.asList(s.getTenantScope().split(",")).contains(String.valueOf(tenantId))) continue;
            SupplierContract c = contractRepository.findBySupplierIdOrderByStartsOnDesc(s.getId()).stream().findFirst().orElse(null);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("supplier", s.getName());
            row.put("category", s.getCategory().name());
            row.put("services", s.getServices());
            row.put("criticality", s.getCriticality().name());
            row.put("dataAccessed", s.getDataAccessed());
            row.put("dataLocation", s.getDataLocation());
            row.put("subProcessors", Objects.toString(s.getSubProcessors(), ""));
            row.put("contract", c == null ? "" : c.getReference() + " from " + c.getStartsOn() + (c.getEndsOn() == null ? "" : " to " + c.getEndsOn()));
            row.put("incidentNotificationHours", c == null || c.getIncidentNotificationHours() == null ? "" : c.getIncidentNotificationHours());
            row.put("lastReview", Objects.toString(s.getLastReviewOn(), ""));
            row.put("exitPlanTested", Objects.toString(s.getExitTestedOn(), ""));
            row.put("status", s.getStatus().name());
            out.add(row);
        }
        return out;
    }

    public static String csv(List<Map<String, Object>> rows) {
        List<String> cols = List.of("supplier", "category", "services", "criticality", "dataAccessed", "dataLocation", "subProcessors", "contract",
                "incidentNotificationHours", "lastReview", "exitPlanTested", "status");
        StringBuilder b = new StringBuilder(String.join(",", cols)).append('\n');
        for (Map<String, Object> r : rows) {
            b.append(cols.stream().map(c -> {
                String v = String.valueOf(r.get(c));
                return v.contains(",") || v.contains("\"") || v.contains("\n") ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
            }).collect(Collectors.joining(","))).append('\n');
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- helpers

    private SupplierView view(Supplier s) {
        return new SupplierView(s, assessmentRepository.findBySupplierIdOrderByCreatedAtDesc(s.getId()), contractRepository.findBySupplierIdOrderByStartsOnDesc(s.getId()),
                exitTestRepository.findBySupplierIdOrderByStartedAtDesc(s.getId()), routesOf(s), gaps(s));
    }

    List<String> gaps(Supplier s) {
        List<String> g = new ArrayList<>();
        if (s.getStatus() != Supplier.Status.ACTIVE) return g;
        if (s.getNextReviewOn() == null || s.getNextReviewOn().isBefore(LocalDate.now())) g.add("review overdue (due " + s.getNextReviewOn() + ")");
        if (s.getCriticality() == Supplier.Criticality.CRITICAL) {
            if (s.getExitTestedOn() == null || s.getExitTestedOn().isBefore(LocalDate.now().minusYears(1))) g.add("exit plan not tested in the last year");
            SupplierContract c = contractRepository.findBySupplierIdOrderByStartsOnDesc(s.getId()).stream().findFirst().orElse(null);
            if (c != null && c.getEndsOn() != null && c.getEndsOn().isBefore(LocalDate.now().plusDays(90))) g.add("contract ends " + c.getEndsOn());
            for (SupplierAssessment a : assessmentRepository.findBySupplierIdOrderByCreatedAtDesc(s.getId()).stream().limit(1).toList()) {
                List<Certificate> certs = JSON.readValue(a.getCertificates(), JSON.getTypeFactory().constructCollectionType(List.class, Certificate.class));
                if (certs.stream().noneMatch(c2 -> c2.expiresOn() != null && c2.expiresOn().isAfter(LocalDate.now()))) g.add("no current security certificate");
            }
        }
        return g;
    }

    private List<ProviderRoute> routesOf(Supplier s) {
        return routeRepository.findByPrimarySupplierIdOrSecondarySupplierId(s.getId(), s.getId());
    }

    private static List<UUID> scope(Supplier s) {
        return "ALL".equals(s.getTenantScope()) ? null : Arrays.stream(s.getTenantScope().split(",")).map(UUID::fromString).toList();
    }

    private Supplier find(UUID id) {
        return supplierRepository.findById(id).orElseThrow(() -> new AfriException("Supplier not found", ResponseEnum.NOT_FOUND));
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
