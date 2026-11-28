package tz.com.microfinace.reporting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.accounting.services.ReportService.AccountNet;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.documentGeneration.services.OfferPdf;
import tz.com.microfinace.localisation.services.BusinessCalendar;
import tz.com.microfinace.reporting.entities.Insider;
import tz.com.microfinace.reporting.entities.RegulatoryFile;
import tz.com.microfinace.reporting.entities.RegulatoryObligation;
import tz.com.microfinace.reporting.entities.RegulatoryReturn;
import tz.com.microfinace.reporting.repositories.InsiderRepository;
import tz.com.microfinace.reporting.repositories.RegulatoryFileRepository;
import tz.com.microfinace.reporting.repositories.RegulatoryObligationRepository;
import tz.com.microfinace.reporting.repositories.RegulatoryReturnRepository;
import tz.com.microfinace.reporting.services.RegulatoryTemplates.Frequency;
import tz.com.microfinace.reporting.services.RegulatoryTemplates.Section;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Regulatory reporting and submission (BP-40, FR-CMP-04): the calendar of returns, each generated as at its reporting
 * date from the EOD portfolio snapshot (the reporting store) and the regulatory book, validated (totals agree with the
 * GL, mandatory fields, limits, consistency with the other returns of the period), exceptions cleared with a reason,
 * reviewed, approved by a third person, exported (XML, CSV, PDF) and submitted with the exact file archived.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RegulatoryReporting {
    static final JsonMapper JSON = JsonMapper.builder().enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100), TOLERANCE = BigDecimal.ONE;
    /** Large exposures are listed from this share of core capital; above the limit is a breach (defaults; set by the regulator). */
    static final BigDecimal LARGE_EXPOSURE_PCT = BigDecimal.valueOf(5), SINGLE_OBLIGOR_LIMIT_PCT = BigDecimal.valueOf(25);

    private final RegulatoryObligationRepository obligationRepository;
    @org.springframework.beans.factory.annotation.Value("${regulatory.xbrl.namespace:http://regulator.example/xbrl/mfi}")
    private String xbrlNamespace = "http://regulator.example/xbrl/mfi";
    @org.springframework.beans.factory.annotation.Value("${regulatory.xbrl.prefix:mfi}")
    private String xbrlPrefix = "mfi";
    @org.springframework.beans.factory.annotation.Value("${regulatory.submission.url:}")
    private String submissionUrl;
    @org.springframework.beans.factory.annotation.Value("${regulatory.submission.api-key:}")
    private String submissionKey;
    private final RegulatoryReturnRepository returnRepository;
    private final RegulatoryFileRepository fileRepository;
    private final InsiderRepository insiderRepository;
    private final ReportService reportService;
    private final TenantService tenantService;
    private final BusinessCalendar calendar;
    private final ApplicationEventPublisher eventPublisher;
    @PersistenceContext
    private EntityManager entityManager;

    public record ObligationRequest(String templateCode, Integer dueDays, UUID ownerId, Integer remindDays, Boolean active) {
    }

    public record GenerateRequest(String templateCode, String period, String resubmissionReason) {
    }

    public record Clearance(String code, String reason) {
    }

    public record SubmitRequest(RegulatoryReturn.Format format, String channel, String reference) {
    }

    public record CalendarItem(String templateCode, String name, String period, LocalDate reportingDate, LocalDate dueOn, String status, UUID returnId,
                               Integer version, UUID ownerId) {
    }

    public record Check(String code, String description, boolean passed, String detail, boolean clearable, String clearance, UUID clearedBy) {
    }

    public record ReturnView(RegulatoryReturn regulatoryReturn, Map<String, Object> data, List<Check> validations) {
    }

    public record Export(String fileName, String contentType, byte[] content) {
    }

    public record InsiderRequest(UUID customerId, Insider.Relationship relationship, LocalDate fromDate, String note) {
    }

    /** RegulatoryReturnDue: for the owner's console; the calendar shows the same. */
    public record RegulatoryReturnDue(UUID tenantId, String templateCode, String period, LocalDate dueOn, UUID ownerId, boolean overdue) {
    }

    // ---------------------------------------------------------------- calendar

    /** The country's returns as obligations (owner: whoever sets them up, until changed). */
    @Transactional
    public List<RegulatoryObligation> seed(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        TenantResponse t = tenantService.getTenant(tenantId);
        for (RegulatoryTemplates.Template tpl : RegulatoryTemplates.forCountry(t.getCountryCode())) {
            if (obligationRepository.existsByTenantIdAndTemplateCode(tenantId, tpl.code())) continue;
            RegulatoryObligation o = new RegulatoryObligation();
            o.setTenantId(tenantId);
            o.setTemplateCode(tpl.code());
            o.setName(tpl.name());
            o.setFrequency(tpl.frequency());
            o.setDueDays(tpl.dueDays());
            o.setOwnerId(ctx.userId());
            o.setCreatedBy(ctx.userId());
            obligationRepository.save(o);
        }
        return obligationRepository.findByTenantIdOrderByTemplateCode(tenantId);
    }

    @Transactional
    public RegulatoryObligation updateObligation(UUID id, ObligationRequest r, AuthContext ctx) {
        RegulatoryObligation o = obligationRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Obligation not found", ResponseEnum.NOT_FOUND));
        if (r == null) throw new AfriException("Give the changes", ResponseEnum.VALIDATION_ERROR);
        if (r.dueDays() != null) {
            if (r.dueDays() < 1 || r.dueDays() > 120) throw new AfriException("Due 1 to 120 days after the period", ResponseEnum.VALIDATION_ERROR);
            o.setDueDays(r.dueDays());
        }
        if (r.remindDays() != null) o.setRemindDays(Math.max(0, r.remindDays()));
        if (r.ownerId() != null) o.setOwnerId(r.ownerId());
        if (r.active() != null) o.setActive(r.active());
        return obligationRepository.save(o);
    }

    @Transactional(readOnly = true)
    public List<RegulatoryObligation> obligations(AuthContext ctx) {
        return obligationRepository.findByTenantIdOrderByTemplateCode(requireTenant(ctx));
    }

    /** Each return due in the window, and any earlier one not submitted (overdue). */
    @Transactional(readOnly = true)
    public List<CalendarItem> calendar(LocalDate from, LocalDate to, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate start = from == null ? LocalDate.now().minusMonths(3) : from, end = to == null ? LocalDate.now().plusMonths(3) : to;
        return items(tenantId, start, end);
    }

    private List<CalendarItem> items(UUID tenantId, LocalDate start, LocalDate end) {
        List<CalendarItem> out = new ArrayList<>();
        for (RegulatoryObligation o : obligationRepository.findByTenantIdOrderByTemplateCode(tenantId)) {
            if (!o.isActive()) continue;
            for (String p : periods(o.getFrequency(), start.minusMonths(13), end)) {
                LocalDate rd = periodEnd(o.getFrequency(), p), due = calendar.onOrAfter(tenantId, rd.plusDays(o.getDueDays()));
                if (o.getCreatedAt() != null && due.isBefore(o.getCreatedAt().toLocalDate())) continue; // owed from when the calendar was set up
                RegulatoryReturn latest = returnRepository.findByTenantIdAndTemplateCodeAndPeriodOrderByVersionDesc(tenantId, o.getTemplateCode(), p).stream()
                        .filter(x -> x.getStatus() != RegulatoryReturn.Status.DISCARDED).findFirst().orElse(null);
                boolean submitted = latest != null && (latest.getStatus() == RegulatoryReturn.Status.SUBMITTED || latest.getStatus() == RegulatoryReturn.Status.SUPERSEDED);
                boolean inWindow = !due.isBefore(start) && !due.isAfter(end), overdue = !submitted && due.isBefore(LocalDate.now()) && rd.isAfter(LocalDate.now().minusMonths(13));
                if (!inWindow && !overdue) continue;
                String status = submitted ? "SUBMITTED" : overdue ? "OVERDUE" : !due.isAfter(LocalDate.now().plusDays(o.getRemindDays())) && !rd.isAfter(LocalDate.now())
                        ? "DUE_SOON" : latest == null ? "NOT_STARTED" : latest.getStatus().name();
                if (latest != null && !submitted && !overdue && !"DUE_SOON".equals(status)) status = latest.getStatus().name();
                out.add(new CalendarItem(o.getTemplateCode(), o.getName(), p, rd, due, status, latest == null ? null : latest.getId(),
                        latest == null ? null : latest.getVersion(), o.getOwnerId()));
            }
        }
        out.sort(Comparator.comparing(CalendarItem::dueOn));
        return out;
    }

    /** Daily: owners of returns due soon or overdue are reminded. */
    @Scheduled(cron = "${regulatory.reminder-cron:0 0 7 * * *}")
    @SchedulerLock(name = "regulatoryReminders", lockAtMostFor = "PT30M")
    @Transactional(readOnly = true)
    public void remind() {
        Set<UUID> tenants = obligationRepository.findByActiveTrue().stream().map(RegulatoryObligation::getTenantId).collect(Collectors.toSet());
        for (UUID tenantId : tenants) {
            for (CalendarItem i : items(tenantId, LocalDate.now().minusMonths(13), LocalDate.now().plusDays(31))) {
                if (!"DUE_SOON".equals(i.status()) && !"OVERDUE".equals(i.status())) continue;
                log.warn("REGULATORY_RETURN_{} tenant {} {} {} due {} (owner {})", i.status(), tenantId, i.templateCode(), i.period(), i.dueOn(), i.ownerId());
                eventPublisher.publishEvent(new RegulatoryReturnDue(tenantId, i.templateCode(), i.period(), i.dueOn(), i.ownerId(), "OVERDUE".equals(i.status())));
            }
        }
    }

    // ---------------------------------------------------------------- generate and validate

    @Transactional
    public ReturnView generate(GenerateRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.templateCode() == null) throw new AfriException("Give the template and the period", ResponseEnum.VALIDATION_ERROR);
        RegulatoryObligation o = obligationRepository.findByTenantIdOrderByTemplateCode(tenantId).stream().filter(x -> x.getTemplateCode().equals(r.templateCode())).findFirst()
                .orElseThrow(() -> new AfriException("The institution has no obligation " + r.templateCode() + "; set up the calendar first", ResponseEnum.NOT_FOUND));
        String period = normalise(o.getFrequency(), r.period());
        LocalDate periodEnd = periodEnd(o.getFrequency(), period), periodStart = periodStart(o.getFrequency(), period);
        if (periodStart.isAfter(LocalDate.now())) throw new AfriException("The period has not started", ResponseEnum.VALIDATION_ERROR);
        List<RegulatoryReturn> versions = returnRepository.findByTenantIdAndTemplateCodeAndPeriodOrderByVersionDesc(tenantId, o.getTemplateCode(), period);
        boolean resubmission = versions.stream().anyMatch(v -> v.getStatus() == RegulatoryReturn.Status.SUBMITTED);
        if (resubmission && (r.resubmissionReason() == null || r.resubmissionReason().isBlank())) {
            throw new AfriException("This period was submitted; a new version is a resubmission: give the reason", ResponseEnum.VALIDATION_ERROR);
        }
        for (RegulatoryReturn v : versions) {
            if (v.getStatus() != RegulatoryReturn.Status.SUBMITTED && v.getStatus() != RegulatoryReturn.Status.SUPERSEDED && v.getStatus() != RegulatoryReturn.Status.DISCARDED) {
                v.setStatus(RegulatoryReturn.Status.DISCARDED); // an unsubmitted draft gives way to the new one
                returnRepository.save(v);
            }
        }
        LocalDate asOf = periodEnd.isAfter(LocalDate.now()) ? LocalDate.now() : periodEnd;
        RegulatoryTemplates.Template tpl = RegulatoryTemplates.find(o.getTemplateCode());
        Map<String, Object> data = new LinkedHashMap<>();
        List<Check> checks = new ArrayList<>();
        Context c = new Context(tenantId, asOf, periodStart, periodEnd);
        for (Section s : tpl.sections()) data.put(s.name(), section(s, c, checks));
        checks.add(0, mandatory(tenantId));
        checks.add(1, new Check("PERIOD_ENDED", "The period is over: the reporting date is its last day", periodEnd.isBefore(LocalDate.now()),
                "as at " + asOf + "; the period ends " + periodEnd, false, null, null));
        checks.addAll(crossReport(tenantId, period, o.getTemplateCode(), data));
        RegulatoryReturn x = new RegulatoryReturn();
        x.setTenantId(tenantId);
        x.setObligationId(o.getId());
        x.setTemplateCode(o.getTemplateCode());
        x.setPeriod(period);
        x.setReportingDate(asOf);
        x.setDueOn(calendar.onOrAfter(tenantId, periodEnd.plusDays(o.getDueDays())));
        x.setVersion(versions.stream().mapToInt(RegulatoryReturn::getVersion).max().orElse(0) + 1);
        x.setData(JSON.writeValueAsString(data));
        x.setValidations(JSON.writeValueAsString(checks));
        x.setStatus(open(checks) ? RegulatoryReturn.Status.EXCEPTIONS : RegulatoryReturn.Status.GENERATED);
        x.setGeneratedBy(ctx.userId());
        x.setResubmissionReason(resubmission ? r.resubmissionReason().trim() : null);
        x.setCreatedBy(ctx.userId());
        returnRepository.save(x);
        log.info("Regulatory return {} {} v{} generated for tenant {} by {}: {} ({} exception(s))", x.getTemplateCode(), period, x.getVersion(), tenantId, ctx.userId(),
                x.getStatus(), checks.stream().filter(k -> !k.passed()).count());
        return view(x);
    }

    /** A failed check explained (a clearable one only: the period not being over cannot be explained away). */
    @Transactional
    public ReturnView clear(UUID id, Clearance r, AuthContext ctx) {
        RegulatoryReturn x = find(id, ctx);
        if (x.getStatus() != RegulatoryReturn.Status.EXCEPTIONS && x.getStatus() != RegulatoryReturn.Status.GENERATED) {
            throw new AfriException("The return is " + x.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        if (r == null || r.code() == null || r.reason() == null || r.reason().isBlank()) throw new AfriException("Give the check and the explanation", ResponseEnum.VALIDATION_ERROR);
        List<Check> checks = new ArrayList<>(checks(x));
        int i = indexOf(checks, r.code());
        Check k = checks.get(i);
        if (k.passed()) throw new AfriException(r.code() + " passed", ResponseEnum.VALIDATION_ERROR);
        if (!k.clearable()) throw new AfriException(r.code() + " cannot be explained away: " + k.detail(), ResponseEnum.VALIDATION_ERROR);
        checks.set(i, new Check(k.code(), k.description(), false, k.detail(), true, r.reason().trim(), ctx.userId()));
        x.setValidations(JSON.writeValueAsString(checks));
        x.setStatus(open(checks) ? RegulatoryReturn.Status.EXCEPTIONS : RegulatoryReturn.Status.GENERATED);
        return view(returnRepository.save(x));
    }

    @Transactional
    public ReturnView review(UUID id, String comment, AuthContext ctx) {
        RegulatoryReturn x = find(id, ctx);
        if (x.getStatus() == RegulatoryReturn.Status.EXCEPTIONS) throw new AfriException("Clear the exceptions first", ResponseEnum.VALIDATION_ERROR);
        if (x.getStatus() != RegulatoryReturn.Status.GENERATED) throw new AfriException("The return is " + x.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(x.getGeneratedBy(), ctx.userId());
        x.setStatus(RegulatoryReturn.Status.REVIEWED);
        x.setReviewedBy(ctx.userId());
        x.setReviewedAt(LocalDateTime.now());
        x.setReviewComment(comment == null || comment.isBlank() ? null : comment.trim());
        return view(returnRepository.save(x));
    }

    /** The CEO or delegated officer: neither who generated nor who reviewed it; the period must be over. */
    @Transactional
    public ReturnView approve(UUID id, AuthContext ctx) {
        RegulatoryReturn x = find(id, ctx);
        if (x.getStatus() != RegulatoryReturn.Status.REVIEWED) throw new AfriException("Only a reviewed return is approved; it is " + x.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(x.getGeneratedBy(), ctx.userId());
        AccessChangeRequest.requireDifferent(x.getReviewedBy(), ctx.userId());
        Check ended = checks(x).stream().filter(k -> k.code().equals("PERIOD_ENDED")).findFirst().orElseThrow();
        if (!ended.passed()) throw new AfriException("The period is not over (" + ended.detail() + "): generate it again after the period end", ResponseEnum.VALIDATION_ERROR);
        x.setStatus(RegulatoryReturn.Status.APPROVED);
        x.setApprovedBy(ctx.userId());
        x.setApprovedAt(LocalDateTime.now());
        return view(returnRepository.save(x));
    }

    @Transactional(readOnly = true)
    public Export export(UUID id, RegulatoryReturn.Format format, AuthContext ctx) {
        return render(find(id, ctx), format == null ? RegulatoryReturn.Format.XML : format);
    }

    /** The file is rendered once, archived byte for byte with its hash, and the earlier submission of the period superseded. */
    @Transactional
    public ReturnView submit(UUID id, SubmitRequest r, AuthContext ctx) {
        RegulatoryReturn x = find(id, ctx);
        if (x.getStatus() != RegulatoryReturn.Status.APPROVED) throw new AfriException("Only an approved return is submitted; it is " + x.getStatus(), ResponseEnum.VALIDATION_ERROR);
        boolean viaApi = r != null && "API".equalsIgnoreCase(r.channel()) && (r.reference() == null || r.reference().isBlank());
        if (r == null || r.format() == null || r.channel() == null || r.channel().isBlank() || (!viaApi && (r.reference() == null || r.reference().isBlank()))) {
            throw new AfriException("Give the format, the channel (PORTAL, API, EMAIL) and the regulator's acknowledgement reference", ResponseEnum.VALIDATION_ERROR);
        }
        Export file = render(x, r.format());
        // API without a reference: the file is sent to the regulator's endpoint now and its acknowledgement is the reference
        String reference = viaApi ? sendToRegulator(x, file) : r.reference().trim();
        RegulatoryFile f = new RegulatoryFile();
        f.setTenantId(x.getTenantId());
        f.setReturnId(x.getId());
        f.setFileName(file.fileName());
        f.setContentType(file.contentType());
        f.setContent(file.content());
        f.setSha256(sha256(file.content()));
        f.setCreatedBy(ctx.userId());
        fileRepository.save(f);
        for (RegulatoryReturn v : returnRepository.findByTenantIdAndTemplateCodeAndPeriodOrderByVersionDesc(x.getTenantId(), x.getTemplateCode(), x.getPeriod())) {
            if (v.getStatus() == RegulatoryReturn.Status.SUBMITTED) {
                v.setStatus(RegulatoryReturn.Status.SUPERSEDED);
                returnRepository.save(v);
            }
        }
        x.setStatus(RegulatoryReturn.Status.SUBMITTED);
        x.setFormat(r.format());
        x.setFileId(f.getId());
        x.setFileName(f.getFileName());
        x.setFileSha256(f.getSha256());
        x.setSubmissionChannel(r.channel().trim().toUpperCase(Locale.ROOT));
        x.setSubmissionReference(reference);
        x.setSubmittedBy(ctx.userId());
        x.setSubmittedAt(LocalDateTime.now());
        log.info("Regulatory return {} {} v{} submitted by {} via {} ({}), file {} sha256 {}", x.getTemplateCode(), x.getPeriod(), x.getVersion(), ctx.userId(),
                x.getSubmissionChannel(), x.getSubmissionReference(), f.getFileName(), f.getSha256());
        return view(returnRepository.save(x));
    }

    /**
     * Sends a return to the regulator's submission API ({@code regulatory.submission.url}, bearer
     * {@code regulatory.submission.api-key}) as multipart (file, template, period, version, licence); the answer's
     * "reference" (or "acknowledgement") is the acknowledgement kept with the return.
     */
    String sendToRegulator(RegulatoryReturn x, Export file) {
        if (submissionUrl == null || submissionUrl.isBlank()) {
            throw new AfriException("No regulator API is configured (regulatory.submission.url): upload on the portal and record its reference", ResponseEnum.VALIDATION_ERROR);
        }
        try {
            String boundary = "mf" + java.util.UUID.randomUUID().toString().replace("-", "");
            java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
            TenantResponse t = tenantService.getTenant(x.getTenantId());
            for (String[] field : new String[][]{{"template", x.getTemplateCode()}, {"period", x.getPeriod()}, {"version", String.valueOf(x.getVersion())},
                    {"licence", t.getLicenceNo() == null ? "" : t.getLicenceNo()}}) {
                body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field[0] + "\"\r\n\r\n" + field[1] + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + file.fileName() + "\"\r\nContent-Type: "
                    + file.contentType() + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(file.content());
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            java.net.http.HttpRequest.Builder req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(submissionUrl)).timeout(java.time.Duration.ofSeconds(60))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary).POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
            if (submissionKey != null && !submissionKey.isBlank()) req.header("Authorization", "Bearer " + submissionKey);
            java.net.http.HttpResponse<String> resp = java.net.http.HttpClient.newHttpClient().send(req.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 300) throw new AfriException("The regulator's API refused the return: HTTP " + resp.statusCode() + " " + resp.body(), ResponseEnum.VALIDATION_ERROR);
            Map<?, ?> ack = JSON.readValue(resp.body(), Map.class);
            Object ref = ack.get("reference") != null ? ack.get("reference") : ack.get("acknowledgement");
            if (ref == null) throw new AfriException("The regulator's API gave no reference: " + resp.body(), ResponseEnum.VALIDATION_ERROR);
            return String.valueOf(ref);
        } catch (AfriException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AfriException("Submission interrupted", ResponseEnum.VALIDATION_ERROR);
        } catch (Exception e) {
            throw new AfriException("The regulator's API could not be reached: " + e.getMessage(), ResponseEnum.VALIDATION_ERROR);
        }
    }

    /** The archived file exactly as submitted. */
    @Transactional(readOnly = true)
    public Export submittedFile(UUID id, AuthContext ctx) {
        RegulatoryReturn x = find(id, ctx);
        if (x.getFileId() == null) throw new AfriException("Nothing was submitted for this version", ResponseEnum.NOT_FOUND);
        RegulatoryFile f = fileRepository.findByIdAndTenantId(x.getFileId(), x.getTenantId()).orElseThrow();
        if (!sha256(f.getContent()).equals(f.getSha256())) throw new IllegalStateException("The archived file of " + x.getTemplateCode() + " " + x.getPeriod() + " does not match its hash");
        return new Export(f.getFileName(), f.getContentType(), f.getContent());
    }

    @Transactional(readOnly = true)
    public ReturnView get(UUID id, AuthContext ctx) {
        return view(find(id, ctx));
    }

    @Transactional(readOnly = true)
    public List<RegulatoryReturn> returns(AuthContext ctx) {
        return returnRepository.findByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    // ---------------------------------------------------------------- insiders

    @Transactional
    public Insider addInsider(InsiderRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.customerId() == null || r.relationship() == null) throw new AfriException("Give the customer and the relationship", ResponseEnum.VALIDATION_ERROR);
        Insider i = new Insider();
        i.setTenantId(tenantId);
        i.setCustomerId(r.customerId());
        i.setRelationship(r.relationship());
        i.setFromDate(r.fromDate() == null ? LocalDate.now() : r.fromDate());
        i.setNote(r.note());
        i.setCreatedBy(ctx.userId());
        return insiderRepository.save(i);
    }

    @Transactional
    public Insider endInsider(UUID id, LocalDate toDate, AuthContext ctx) {
        Insider i = insiderRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Not found", ResponseEnum.NOT_FOUND));
        i.setToDate(toDate == null ? LocalDate.now() : toDate);
        return insiderRepository.save(i);
    }

    @Transactional(readOnly = true)
    public List<Insider> insiders(AuthContext ctx) {
        return insiderRepository.findByTenantIdOrderByCreatedAt(requireTenant(ctx));
    }

    // ---------------------------------------------------------------- sections

    record Context(UUID tenantId, LocalDate asOf, LocalDate from, LocalDate to) {
    }

    record LoanRow(UUID loanId, String loanNo, UUID customerId, UUID branchId, UUID productId, int dpd, String parClass, BigDecimal outstanding, BigDecimal provisionRequired) {
    }

    private Map<String, Object> section(Section s, Context c, List<Check> checks) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", s.title);
        Map<String, Object> metrics = new LinkedHashMap<>();
        m.put("metrics", metrics);
        switch (s) {
            case PORTFOLIO_QUALITY -> {
                Portfolio p = portfolio(c, checks);
                BigDecimal total = p.total();
                metrics.put("source", p.source());
                metrics.put("activeLoans", p.rows().size());
                metrics.put("portfolioOutstanding", total);
                for (int days : new int[]{1, 30, 90}) {
                    BigDecimal at = p.rows().stream().filter(r -> r.dpd() >= days).map(LoanRow::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
                    metrics.put("par" + days, at);
                    metrics.put("par" + days + "Percent", pct(at, total));
                }
                m.put("table", table(List.of("Product", "Loans", "Outstanding", "PAR30", "PAR30 %"), p.rows().stream().collect(Collectors.groupingBy(r -> name("Product", r.productId()),
                        TreeMap::new, Collectors.toList())).entrySet().stream().map(e -> {
                    BigDecimal o = sum(e.getValue()), par = e.getValue().stream().filter(r -> r.dpd() >= 30).map(LoanRow::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
                    return List.<Object>of(e.getKey(), e.getValue().size(), o, par, pct(par, o));
                }).toList()));
                BigDecimal gl = gl(c, "1210", Book.REGULATORY);
                checks.add(new Check("GL_PORTFOLIO", "Loan principal outstanding agrees with GL 1210 (regulatory book)", total.subtract(gl).abs().compareTo(TOLERANCE) <= 0,
                        "portfolio " + total + ", GL " + gl, true, null, null));
            }
            case PROVISIONING -> {
                Portfolio p = portfolio(c, null);
                Map<String, List<LoanRow>> byClass = p.rows().stream().collect(Collectors.groupingBy(LoanRow::parClass, LinkedHashMap::new, Collectors.toList()));
                BigDecimal required = p.rows().stream().map(LoanRow::provisionRequired).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal held = gl(c, "1290", Book.REGULATORY).negate();
                metrics.put("provisionRequired", required);
                metrics.put("provisionHeld", held);
                metrics.put("shortfall", required.subtract(held).max(BigDecimal.ZERO));
                m.put("table", table(List.of("Class", "Loans", "Outstanding", "Provision required"), List.of("CURRENT", "ESPECIALLY_MENTIONED", "SUBSTANDARD", "DOUBTFUL", "LOSS")
                        .stream().map(k -> {
                            List<LoanRow> rows = byClass.getOrDefault(k, List.of());
                            return List.<Object>of(k, rows.size(), sum(rows), rows.stream().map(LoanRow::provisionRequired).reduce(BigDecimal.ZERO, BigDecimal::add));
                        }).toList()));
                checks.add(new Check("GL_PROVISION", "The regulatory provision held (GL 1290) covers the provision required", held.add(TOLERANCE).compareTo(required) >= 0,
                        "required " + required + ", held " + held, true, null, null));
            }
            case LARGE_EXPOSURES -> {
                Portfolio p = portfolio(c, null);
                BigDecimal capital = coreCapital(c);
                metrics.put("coreCapital", capital);
                metrics.put("listedFromPercent", LARGE_EXPOSURE_PCT);
                metrics.put("singleObligorLimitPercent", SINGLE_OBLIGOR_LIMIT_PCT);
                Map<UUID, BigDecimal> byCustomer = new HashMap<>();
                p.rows().forEach(r -> byCustomer.merge(r.customerId(), r.outstanding(), BigDecimal::add));
                List<List<Object>> rows = new ArrayList<>();
                int breaches = 0;
                for (Map.Entry<UUID, BigDecimal> e : byCustomer.entrySet().stream().sorted(Map.Entry.<UUID, BigDecimal>comparingByValue().reversed()).toList()) {
                    BigDecimal share = capital.signum() <= 0 ? HUNDRED : pct(e.getValue(), capital);
                    if (share.compareTo(LARGE_EXPOSURE_PCT) < 0) break;
                    boolean breach = share.compareTo(SINGLE_OBLIGOR_LIMIT_PCT) > 0;
                    if (breach) breaches++;
                    rows.add(List.of(customer(e.getKey()), e.getValue(), share, breach ? "ABOVE LIMIT" : ""));
                }
                metrics.put("largeExposures", rows.size());
                metrics.put("aboveLimit", breaches);
                m.put("table", table(List.of("Borrower", "Outstanding", "% of core capital", "Limit"), rows));
                checks.add(new Check("LARGE_EXPOSURE_LIMIT", "No borrower above " + SINGLE_OBLIGOR_LIMIT_PCT + "% of core capital", breaches == 0 && capital.signum() > 0,
                        capital.signum() <= 0 ? "core capital is " + capital : breaches + " borrower(s) above the limit", true, null, null));
            }
            case INSIDER_LOANS -> {
                Portfolio p = portfolio(c, null);
                Map<UUID, Insider> insiders = new HashMap<>();
                insiderRepository.findByTenantIdOrderByCreatedAt(c.tenantId()).stream()
                        .filter(i -> !i.getFromDate().isAfter(c.asOf()) && (i.getToDate() == null || !i.getToDate().isBefore(c.asOf()))).forEach(i -> insiders.put(i.getCustomerId(), i));
                List<List<Object>> rows = p.rows().stream().filter(r -> insiders.containsKey(r.customerId())).map(r -> List.<Object>of(customer(r.customerId()),
                        insiders.get(r.customerId()).getRelationship().name(), r.loanNo(), r.outstanding(), r.dpd())).toList();
                BigDecimal total = rows.stream().map(r -> (BigDecimal) r.get(3)).reduce(BigDecimal.ZERO, BigDecimal::add);
                metrics.put("insidersRegistered", insiders.size());
                metrics.put("insiderLoans", rows.size());
                metrics.put("insiderOutstanding", total);
                metrics.put("percentOfCoreCapital", pct(total, coreCapital(c)));
                m.put("table", table(List.of("Insider", "Relationship", "Loan", "Outstanding", "Days past due"), rows));
            }
            case CAPITAL_ADEQUACY -> {
                List<AccountNet> bal = reportService.balances(c.tenantId(), null, c.asOf(), Book.REGULATORY);
                BigDecimal assets = bal.stream().filter(a -> a.code().startsWith("1")).map(AccountNet::net).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal cash = bal.stream().filter(a -> a.code().startsWith("11")).map(AccountNet::net).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal capital = coreCapital(c);
                BigDecimal rwa = assets.subtract(cash); // placeholder weights: cash 0%, everything else 100%
                metrics.put("coreCapital", capital);
                metrics.put("totalAssets", assets);
                metrics.put("riskWeightedAssets", rwa);
                metrics.put("coreCapitalToRwaPercent", pct(capital, rwa));
                metrics.put("coreCapitalToAssetsPercent", pct(capital, assets));
                metrics.put("note", "Placeholder risk weights (cash 0%, other assets 100%); replace with the regulator's weights");
            }
            case LIQUIDITY -> {
                List<AccountNet> bal = reportService.balances(c.tenantId(), null, c.asOf(), Book.REGULATORY);
                BigDecimal liquid = bal.stream().filter(a -> a.code().startsWith("11")).map(AccountNet::net).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal deposits = bal.stream().filter(a -> a.code().startsWith("21")).map(AccountNet::net).reduce(BigDecimal.ZERO, BigDecimal::add).negate();
                BigDecimal assets = bal.stream().filter(a -> a.code().startsWith("1")).map(AccountNet::net).reduce(BigDecimal.ZERO, BigDecimal::add);
                metrics.put("liquidAssets", liquid);
                metrics.put("deposits", deposits);
                metrics.put("liquidAssetsToDepositsPercent", pct(liquid, deposits));
                metrics.put("liquidAssetsToTotalAssetsPercent", pct(liquid, assets));
            }
            case DEPOSITS -> {
                List<Object[]> rows = entityManager.createQuery("select s.productId, count(s), coalesce(sum(s.ledgerBalance), 0) from SavingsAccount s where s.tenantId = :t "
                        + "and s.status <> tz.com.microfinace.savings.entities.SavingsAccountStatus.CLOSED group by s.productId", Object[].class).setParameter("t", c.tenantId()).getResultList();
                BigDecimal total = rows.stream().map(r -> (BigDecimal) r[2]).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal gl = reportService.balances(c.tenantId(), null, c.asOf(), Book.REGULATORY).stream().filter(a -> a.code().startsWith("21")).map(AccountNet::net)
                        .reduce(BigDecimal.ZERO, BigDecimal::add).negate();
                metrics.put("accounts", rows.stream().mapToLong(r -> (Long) r[1]).sum());
                metrics.put("balances", total);
                metrics.put("glDeposits", gl);
                m.put("table", table(List.of("Product", "Accounts", "Balance"), rows.stream().map(r -> List.<Object>of(name("Product", (UUID) r[0]), r[1], r[2])).toList()));
                checks.add(new Check("GL_DEPOSITS", "Savings balances agree with the deposit accounts (21xx)", total.subtract(gl).abs().compareTo(TOLERANCE) <= 0,
                        "accounts " + total + ", GL " + gl + (c.asOf().isBefore(LocalDate.now()) ? " (account balances are today's)" : ""), true, null, null));
            }
            case INTEREST_RATES -> {
                List<Object[]> rows = entityManager.createQuery("select l.productId, count(l), avg(l.rate), min(l.apr), max(l.apr), coalesce(sum(l.principal), 0) from Loan l "
                                + "where l.tenantId = :t and l.disbursedOn between :f and :e group by l.productId", Object[].class)
                        .setParameter("t", c.tenantId()).setParameter("f", c.from()).setParameter("e", c.to()).getResultList();
                metrics.put("loansDisbursed", rows.stream().mapToLong(r -> (Long) r[1]).sum());
                m.put("table", table(List.of("Product", "Loans", "Average nominal rate %", "Lowest APR %", "Highest APR %", "Amount"), rows.stream().map(r -> List.<Object>of(
                        name("Product", (UUID) r[0]), r[1], r[2] == null ? "" : BigDecimal.valueOf(((Number) r[2]).doubleValue()).setScale(2, RoundingMode.HALF_UP),
                        r[3] == null ? "" : r[3], r[4] == null ? "" : r[4], r[5])).toList()));
            }
            case KYC_COMPLETENESS -> {
                Map<String, Long> by = new TreeMap<>();
                entityManager.createQuery("select c.kycStatus, count(c) from Customer c where c.tenantId = :t and c.status <> tz.com.microfinace.customer.entities.CustomerStatus.CLOSED "
                        + "group by c.kycStatus", Object[].class).setParameter("t", c.tenantId()).getResultList().forEach(r -> by.put(String.valueOf(r[0]), (Long) r[1]));
                long total = by.values().stream().mapToLong(Long::longValue).sum();
                metrics.put("customers", total);
                metrics.put("byKycStatus", by);
                metrics.put("approvedPercent", pct(BigDecimal.valueOf(by.getOrDefault("APPROVED", 0L)), BigDecimal.valueOf(total)));
            }
            case AML_STATISTICS -> {
                LocalDateTime f = c.from().atStartOfDay(), e = c.to().plusDays(1).atStartOfDay();
                Map<String, Long> alerts = new TreeMap<>();
                entityManager.createQuery("select a.status, count(a) from AmlAlert a where a.tenantId = :t and a.createdAt >= :f and a.createdAt < :e group by a.status", Object[].class)
                        .setParameter("t", c.tenantId()).setParameter("f", f).setParameter("e", e).getResultList().forEach(r -> alerts.put(String.valueOf(r[0]), (Long) r[1]));
                metrics.put("alertsByStatus", alerts);
                metrics.put("casesOpened", entityManager.createQuery("select count(x) from AmlCase x where x.tenantId = :t and x.createdAt >= :f and x.createdAt < :e", Long.class)
                        .setParameter("t", c.tenantId()).setParameter("f", f).setParameter("e", e).getSingleResult());
                metrics.put("strsSubmitted", entityManager.createQuery("select count(x) from StrReport x where x.tenantId = :t and x.submittedAt >= :f and x.submittedAt < :e", Long.class)
                        .setParameter("t", c.tenantId()).setParameter("f", f).setParameter("e", e).getSingleResult());
            }
        }
        return m;
    }

    record Portfolio(String source, List<LoanRow> rows) {
        BigDecimal total() {
            return sum(rows);
        }
    }

    /** The EOD snapshot of the reporting date (or the latest before it); without one, the live book with an exception. */
    private Portfolio portfolio(Context c, List<Check> checks) {
        LocalDate snap = entityManager.createQuery("select max(s.snapshotDate) from ParSnapshot s where s.tenantId = :t and s.snapshotDate <= :d", LocalDate.class)
                .setParameter("t", c.tenantId()).setParameter("d", c.asOf()).getSingleResult();
        List<LoanRow> rows = new ArrayList<>();
        if (snap != null) {
            for (Object[] r : entityManager.createQuery("select s.loanId, s.loanNo, l.customerId, s.branchId, s.productId, s.dpd, s.parClass, s.outstandingPrincipal, s.provisionRequired "
                            + "from ParSnapshot s, Loan l where l.id = s.loanId and s.tenantId = :t and s.snapshotDate = :d", Object[].class)
                    .setParameter("t", c.tenantId()).setParameter("d", snap).getResultList()) {
                rows.add(new LoanRow((UUID) r[0], (String) r[1], (UUID) r[2], (UUID) r[3], (UUID) r[4], (Integer) r[5], r[6].toString(), (BigDecimal) r[7], (BigDecimal) r[8]));
            }
        } else {
            for (Object[] r : entityManager.createQuery("select l.id, l.loanNo, l.customerId, l.branchId, l.productId, l.dpd, coalesce(sum(i.principalDue - i.principalPaid), 0) "
                            + "from Loan l, LoanInstalment i where i.loanId = l.id and l.tenantId = :t and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE "
                            + "group by l.id, l.loanNo, l.customerId, l.branchId, l.productId, l.dpd", Object[].class).setParameter("t", c.tenantId()).getResultList()) {
                int dpd = (Integer) r[5];
                rows.add(new LoanRow((UUID) r[0], (String) r[1], (UUID) r[2], (UUID) r[3], (UUID) r[4], dpd, tz.com.microfinace.eod.entities.ParClass.of(dpd).name(),
                        (BigDecimal) r[6], BigDecimal.ZERO));
            }
        }
        if (checks != null) {
            checks.add(new Check("SNAPSHOT_DATE", "The portfolio is the EOD snapshot of the reporting date", c.asOf().equals(snap),
                    snap == null ? "no EOD snapshot on or before " + c.asOf() + ": today's live portfolio used, provisions not computed" : "snapshot of " + snap, true, null, null));
        }
        return new Portfolio(snap == null ? "live portfolio" : "EOD snapshot " + snap, rows);
    }

    /** Equity and the unclosed result, credit positive, in the regulatory book. */
    private BigDecimal coreCapital(Context c) {
        return reportService.balances(c.tenantId(), null, c.asOf(), Book.REGULATORY).stream().filter(a -> a.code().startsWith("3") || a.type().profitAndLoss())
                .map(AccountNet::net).reduce(BigDecimal.ZERO, BigDecimal::add).negate();
    }

    private BigDecimal gl(Context c, String code, Book book) {
        return reportService.balances(c.tenantId(), null, c.asOf(), book).stream().filter(a -> a.code().startsWith(code)).map(AccountNet::net).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Check mandatory(UUID tenantId) {
        TenantResponse t = tenantService.getTenant(tenantId);
        List<String> missing = new ArrayList<>();
        if (t.getLicenceNo() == null || t.getLicenceNo().isBlank()) missing.add("licence number");
        if (t.getRegulator() == null || t.getRegulator().isBlank()) missing.add("regulator");
        if (t.getLegalName() == null || t.getLegalName().isBlank()) missing.add("legal name");
        return new Check("MANDATORY_FIELDS", "The institution's licence number, regulator and legal name are set", missing.isEmpty(),
                missing.isEmpty() ? "ok" : "missing: " + String.join(", ", missing), true, null, null);
    }

    /** The same figure in two returns of the period must agree (portfolio outstanding, core capital). */
    private List<Check> crossReport(UUID tenantId, String period, String templateCode, Map<String, Object> data) {
        Map<String, Object> mine = figures(data);
        List<Check> out = new ArrayList<>();
        for (RegulatoryReturn other : returnRepository.findByTenantIdAndPeriod(tenantId, period)) {
            if (other.getTemplateCode().equals(templateCode) || other.getStatus() == RegulatoryReturn.Status.DISCARDED || other.getStatus() == RegulatoryReturn.Status.SUPERSEDED) continue;
            Map<String, Object> theirs = figures(JSON.readValue(other.getData(), Map.class));
            for (String k : mine.keySet()) {
                if (!theirs.containsKey(k)) continue;
                BigDecimal a = new BigDecimal(mine.get(k).toString()), b = new BigDecimal(theirs.get(k).toString());
                out.add(new Check("CROSS_" + k, k + " agrees with " + other.getTemplateCode() + " v" + other.getVersion(), a.subtract(b).abs().compareTo(TOLERANCE) <= 0,
                        a + " here, " + b + " there", true, null, null));
            }
        }
        return out;
    }

    private static Map<String, Object> figures(Map<String, Object> data) {
        Map<String, Object> out = new TreeMap<>();
        for (Object s : data.values()) {
            Map<?, ?> metrics = (Map<?, ?>) ((Map<?, ?>) s).get("metrics");
            for (String k : List.of("portfolioOutstanding", "coreCapital")) if (metrics.containsKey(k)) out.put(k, metrics.get(k));
        }
        return out;
    }

    // ---------------------------------------------------------------- rendering

    private Export render(RegulatoryReturn x, RegulatoryReturn.Format f) {
        Map<String, Object> data = JSON.readValue(x.getData(), Map.class);
        TenantResponse t = tenantService.getTenant(x.getTenantId());
        String base = x.getTemplateCode() + "_" + x.getPeriod() + "_v" + x.getVersion();
        return switch (f) {
            case XML -> new Export(base + ".xml", "application/xml", xml(x, t, data).getBytes(StandardCharsets.UTF_8));
            case CSV -> new Export(base + ".csv", "text/csv", csv(x, data).getBytes(StandardCharsets.UTF_8));
            case PDF -> new Export(base + ".pdf", "application/pdf", pdf(x, t, data));
            case XLSX -> new Export(base + ".xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", RegulatoryFormats.excel(x, t, data));
            case XBRL -> new Export(base + ".xbrl", "application/xml", RegulatoryFormats.xbrl(x, t, data, xbrlNamespace, xbrlPrefix,
                    tenantService.getSettings(x.getTenantId()).getBaseCurrency()).getBytes(StandardCharsets.UTF_8));
        };
    }

    private static String xml(RegulatoryReturn x, TenantResponse t, Map<String, Object> data) {
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        b.append("<RegulatoryReturn template=\"").append(esc(x.getTemplateCode())).append("\" period=\"").append(esc(x.getPeriod())).append("\" reportingDate=\"")
                .append(x.getReportingDate()).append("\" version=\"").append(x.getVersion()).append("\">\n");
        b.append("  <Institution name=\"").append(esc(t.getLegalName())).append("\" licence=\"").append(esc(t.getLicenceNo())).append("\" regulator=\"").append(esc(t.getRegulator()))
                .append("\" country=\"").append(esc(t.getCountryCode())).append("\"/>\n");
        for (Map.Entry<String, Object> s : data.entrySet()) {
            Map<?, ?> sec = (Map<?, ?>) s.getValue();
            b.append("  <Section code=\"").append(s.getKey()).append("\" title=\"").append(esc(String.valueOf(sec.get("title")))).append("\">\n");
            ((Map<?, ?>) sec.get("metrics")).forEach((k, v) -> b.append("    <Item key=\"").append(k).append("\">").append(esc(String.valueOf(v))).append("</Item>\n"));
            Map<?, ?> table = (Map<?, ?>) sec.get("table");
            if (table != null) {
                List<?> cols = (List<?>) table.get("columns");
                for (Object row : (List<?>) table.get("rows")) {
                    b.append("    <Row>");
                    List<?> cells = (List<?>) row;
                    for (int i = 0; i < cells.size(); i++) b.append("<Cell name=\"").append(esc(String.valueOf(cols.get(i)))).append("\">").append(esc(String.valueOf(cells.get(i)))).append("</Cell>");
                    b.append("</Row>\n");
                }
            }
            b.append("  </Section>\n");
        }
        return b.append("</RegulatoryReturn>\n").toString();
    }

    private static String csv(RegulatoryReturn x, Map<String, Object> data) {
        StringBuilder b = new StringBuilder("template,period,reporting_date,version\n").append(x.getTemplateCode()).append(',').append(x.getPeriod()).append(',')
                .append(x.getReportingDate()).append(',').append(x.getVersion()).append("\n\nsection,item,value\n");
        for (Map.Entry<String, Object> s : data.entrySet()) {
            Map<?, ?> sec = (Map<?, ?>) s.getValue();
            ((Map<?, ?>) sec.get("metrics")).forEach((k, v) -> b.append(s.getKey()).append(',').append(k).append(',').append(cell(v)).append('\n'));
        }
        for (Map.Entry<String, Object> s : data.entrySet()) {
            Map<?, ?> table = (Map<?, ?>) ((Map<?, ?>) s.getValue()).get("table");
            if (table == null) continue;
            b.append('\n').append(s.getKey()).append('\n').append(((List<?>) table.get("columns")).stream().map(RegulatoryReporting::cell).collect(Collectors.joining(","))).append('\n');
            for (Object row : (List<?>) table.get("rows")) b.append(((List<?>) row).stream().map(RegulatoryReporting::cell).collect(Collectors.joining(","))).append('\n');
        }
        return b.toString();
    }

    private static byte[] pdf(RegulatoryReturn x, TenantResponse t, Map<String, Object> data) {
        List<OfferPdf.ReportTable> tables = new ArrayList<>();
        for (Object s : data.values()) {
            Map<?, ?> sec = (Map<?, ?>) s;
            List<List<String>> kv = new ArrayList<>();
            ((Map<?, ?>) sec.get("metrics")).forEach((k, v) -> kv.add(List.of(String.valueOf(k), String.valueOf(v))));
            tables.add(new OfferPdf.ReportTable(String.valueOf(sec.get("title")), List.of(), kv));
            Map<?, ?> table = (Map<?, ?>) sec.get("table");
            if (table != null && !((List<?>) table.get("rows")).isEmpty()) {
                tables.add(new OfferPdf.ReportTable("", ((List<?>) table.get("columns")).stream().map(String::valueOf).toList(),
                        ((List<?>) table.get("rows")).stream().map(r -> ((List<?>) r).stream().map(String::valueOf).toList()).toList()));
            }
        }
        return OfferPdf.report(t.getLegalName(), RegulatoryTemplates.find(x.getTemplateCode()).name(),
                List.of("Licence " + t.getLicenceNo() + ", " + t.getRegulator(), "Period " + x.getPeriod() + ", as at " + x.getReportingDate() + ", version " + x.getVersion()), tables);
    }

    // ---------------------------------------------------------------- helpers

    static List<String> periods(Frequency f, LocalDate from, LocalDate to) {
        List<String> out = new ArrayList<>();
        for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(to)); m = m.plusMonths(1)) {
            String p = switch (f) {
                case MONTHLY -> m.toString();
                case QUARTERLY -> m.getMonthValue() % 3 == 0 ? m.getYear() + "-Q" + (m.getMonthValue() / 3) : null;
                case ANNUAL -> m.getMonthValue() == 12 ? String.valueOf(m.getYear()) : null;
            };
            if (p != null) out.add(p);
        }
        return out;
    }

    static String normalise(Frequency f, String period) {
        if (period == null || period.isBlank()) throw new AfriException("Give the period (2026-10, 2026-Q3 or 2026)", ResponseEnum.VALIDATION_ERROR);
        String p = period.trim().toUpperCase(Locale.ROOT);
        boolean ok = switch (f) {
            case MONTHLY -> p.matches("\\d{4}-\\d{2}");
            case QUARTERLY -> p.matches("\\d{4}-Q[1-4]");
            case ANNUAL -> p.matches("\\d{4}");
        };
        if (!ok) throw new AfriException("A " + f + " return's period looks like " + (f == Frequency.MONTHLY ? "2026-10" : f == Frequency.QUARTERLY ? "2026-Q3" : "2026"),
                ResponseEnum.VALIDATION_ERROR);
        return p;
    }

    static LocalDate periodEnd(Frequency f, String p) {
        return switch (f) {
            case MONTHLY -> YearMonth.parse(p).atEndOfMonth();
            case QUARTERLY -> YearMonth.of(Integer.parseInt(p.substring(0, 4)), Integer.parseInt(p.substring(6)) * 3).atEndOfMonth();
            case ANNUAL -> LocalDate.of(Integer.parseInt(p), 12, 31);
        };
    }

    static LocalDate periodStart(Frequency f, String p) {
        return switch (f) {
            case MONTHLY -> YearMonth.parse(p).atDay(1);
            case QUARTERLY -> YearMonth.of(Integer.parseInt(p.substring(0, 4)), Integer.parseInt(p.substring(6)) * 3 - 2).atDay(1);
            case ANNUAL -> LocalDate.of(Integer.parseInt(p), 1, 1);
        };
    }

    private String name(String entity, UUID id) {
        if (id == null) return "-";
        return entityManager.createQuery("select x.name from " + entity + " x where x.id = :id", String.class).setParameter("id", id).getResultStream().findFirst().orElse(id.toString());
    }

    private String customer(UUID id) {
        return entityManager.createQuery("select c from Customer c where c.id = :id", tz.com.microfinace.customer.entities.Customer.class).setParameter("id", id)
                .getResultStream().findFirst().map(c -> c.getCustomerNo() + " " + c.getDisplayName()).orElse(String.valueOf(id)); // the name is encrypted: read through the entity
    }

    private static Map<String, Object> table(List<String> columns, List<List<Object>> rows) {
        return Map.of("columns", columns, "rows", rows);
    }

    private static BigDecimal sum(List<LoanRow> rows) {
        return rows.stream().map(LoanRow::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static BigDecimal pct(BigDecimal part, BigDecimal whole) {
        return whole == null || whole.signum() == 0 ? BigDecimal.ZERO : part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
    }

    private static boolean open(List<Check> checks) {
        return checks.stream().anyMatch(k -> !k.passed() && k.clearable() && k.clearance() == null);
    }

    private List<Check> checks(RegulatoryReturn x) {
        return JSON.readValue(x.getValidations(), JSON.getTypeFactory().constructCollectionType(List.class, Check.class));
    }

    private static int indexOf(List<Check> checks, String code) {
        for (int i = 0; i < checks.size(); i++) if (checks.get(i).code().equals(code)) return i;
        throw new AfriException("No check " + code, ResponseEnum.NOT_FOUND);
    }

    private ReturnView view(RegulatoryReturn x) {
        return new ReturnView(x, JSON.readValue(x.getData(), Map.class), checks(x));
    }

    private RegulatoryReturn find(UUID id, AuthContext ctx) {
        return returnRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Return not found", ResponseEnum.NOT_FOUND));
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String cell(Object v) {
        String s = String.valueOf(v);
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
