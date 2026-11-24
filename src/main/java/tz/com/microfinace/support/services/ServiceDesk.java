package tz.com.microfinace.support.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.loans.entities.LoanInstalment;
import tz.com.microfinace.loans.repositories.LoanInstalmentRepository;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;
import tz.com.microfinace.selfService.entities.Complaint;
import tz.com.microfinace.selfService.repositories.ComplaintRepository;
import tz.com.microfinace.support.entities.ComplaintNote;
import tz.com.microfinace.support.entities.ComplaintRemedy;
import tz.com.microfinace.support.repositories.ComplaintNoteRepository;
import tz.com.microfinace.support.repositories.ComplaintRemedyRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * The complaints and service desk (BP-43). A complaint is logged from any channel (or referred by the regulator or
 * ombudsman, with their deadline) and acknowledged by SMS with its ticket number; its severity sets the SLA. It is
 * assigned and investigated; a disputed instalment stops drawing penalties while the dispute is open. A resolution is
 * proposed, with any refund or penalty waiver applied on a second person's approval; the customer confirms or
 * escalates; it closes with a root cause. Analytics: within SLA, repeat complainants, complaints per 1,000 customers,
 * root causes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ServiceDesk {
    static final Map<Complaint.Severity, Integer> SLA_DAYS = Map.of(Complaint.Severity.LOW, 15, Complaint.Severity.MEDIUM, 10, Complaint.Severity.HIGH, 5,
            Complaint.Severity.CRITICAL, 2);
    static final String COMPENSATION = "5480";
    static final Set<Complaint.Status> OPEN = EnumSet.of(Complaint.Status.OPEN, Complaint.Status.ASSIGNED, Complaint.Status.PROPOSED, Complaint.Status.ESCALATED);

    private final ComplaintRepository complaintRepository;
    private final ComplaintNoteRepository noteRepository;
    private final ComplaintRemedyRepository remedyRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final SavingsService savingsService;
    private final SavingsDirectory savingsDirectory;
    private final CustomerService customerService;
    private final GlAccountDirectory glAccounts;
    @Autowired(required = false)
    private OfferSms sms;
    @PersistenceContext
    private EntityManager entityManager;

    public record LogRequest(UUID customerId, String channel, String category, String text, Complaint.Severity severity, Complaint.Source source,
                             String externalReference, LocalDate externalDeadline, String linkedType, UUID linkedId, Integer disputedInstalmentNo, BigDecimal disputedAmount) {
    }

    public record RemedyRequest(ComplaintRemedy.Type type, BigDecimal amount, UUID targetId, String reason) {
    }

    public record ComplaintView(Complaint complaint, List<ComplaintNote> notes, List<ComplaintRemedy> remedies, boolean overdue) {
    }

    // ---------------------------------------------------------------- logging and handling (staff)

    /** Logged at the branch, call centre or by SMS, or referred by the regulator: acknowledged with its ticket number. */
    @Transactional
    public Complaint log(LogRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.customerId() == null || blank(r.channel()) || blank(r.text()) || r.severity() == null) {
            throw new AfriException("Give the customer, the channel, the severity and what the complaint is", ResponseEnum.VALIDATION_ERROR);
        }
        String channel = r.channel().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("BRANCH", "PHONE", "SMS", "EMAIL", "APP", "USSD", "REGULATOR", "AGENT").contains(channel)) {
            throw new AfriException("The channel is BRANCH, PHONE, SMS, EMAIL, APP, USSD, AGENT or REGULATOR", ResponseEnum.VALIDATION_ERROR);
        }
        Complaint.Source source = r.source() == null ? Complaint.Source.CUSTOMER : r.source();
        if (source != Complaint.Source.CUSTOMER && (blank(r.externalReference()) || r.externalDeadline() == null)) {
            throw new AfriException("A regulator or ombudsman referral needs their reference and deadline", ResponseEnum.VALIDATION_ERROR);
        }
        Complaint c = new Complaint();
        c.setTenantId(tenantId);
        c.setComplaintNo(DocumentNumbers.next("CP", no -> complaintRepository.existsByTenantIdAndComplaintNo(tenantId, no)));
        c.setCustomerId(customerService.getForKyc(tenantId, r.customerId()).id());
        c.setChannel(channel);
        c.setCategory(blank(r.category()) ? "GENERAL" : r.category().trim().toUpperCase(Locale.ROOT));
        c.setText(r.text().trim());
        c.setSeverity(r.severity());
        c.setSource(source);
        c.setExternalReference(blank(r.externalReference()) ? null : r.externalReference().trim());
        c.setExternalDeadline(r.externalDeadline());
        c.setLinkedType(blank(r.linkedType()) ? null : r.linkedType().trim().toUpperCase(Locale.ROOT));
        c.setLinkedId(r.linkedId());
        c.setDueAt(due(c, LocalDateTime.now()));
        c.setCreatedBy(ctx.userId());
        if (r.disputedInstalmentNo() != null) {
            if (r.linkedId() == null) throw new AfriException("A disputed instalment names its loan (linkedId)", ResponseEnum.VALIDATION_ERROR);
            dispute(c, instalmentRepository.findByLoanIdOrderByNumber(r.linkedId()).stream().filter(i -> i.getNumber() == r.disputedInstalmentNo()).findFirst()
                    .orElseThrow(() -> new AfriException("The loan has no instalment " + r.disputedInstalmentNo(), ResponseEnum.NOT_FOUND)).getId(), r.disputedAmount());
        }
        c = complaintRepository.save(c);
        acknowledge(c);
        return c;
    }

    /** A customer's complaint from the app gets the SLA of its category and an acknowledgement (called by the app flow). */
    @Transactional
    public Complaint triage(UUID complaintId, Complaint.Severity severity, String team, UUID assignee, AuthContext ctx) {
        Complaint c = find(complaintId, ctx);
        requireOpen(c);
        if (severity != null) {
            c.setSeverity(severity);
            c.setDueAt(due(c, c.getCreatedAt() == null ? LocalDateTime.now() : c.getCreatedAt()));
        }
        if (!blank(team)) c.setTeam(team.trim());
        if (assignee != null) {
            c.setAssignedTo(assignee);
            if (c.getStatus() == Complaint.Status.OPEN) c.setStatus(Complaint.Status.ASSIGNED);
        }
        return complaintRepository.save(c);
    }

    @Transactional
    public ComplaintNote note(UUID complaintId, String note, List<UUID> fileIds, AuthContext ctx) {
        Complaint c = find(complaintId, ctx);
        requireOpen(c);
        if (blank(note)) throw new AfriException("Write the note", ResponseEnum.VALIDATION_ERROR);
        ComplaintNote n = new ComplaintNote();
        n.setComplaintId(c.getId());
        n.setNote(note.trim());
        n.setFileIds(fileIds == null || fileIds.isEmpty() ? null : fileIds.stream().map(UUID::toString).collect(Collectors.joining(",")));
        n.setCreatedBy(ctx.userId());
        return noteRepository.save(n);
    }

    /** The resolution proposed to the customer, who confirms or escalates it. */
    @Transactional
    public Complaint propose(UUID complaintId, String resolution, AuthContext ctx) {
        Complaint c = find(complaintId, ctx);
        requireOpen(c);
        if (blank(resolution)) throw new AfriException("Write the resolution offered", ResponseEnum.VALIDATION_ERROR);
        c.setProposedResolution(resolution.trim());
        c.setProposedAt(LocalDateTime.now());
        c.setStatus(Complaint.Status.PROPOSED);
        c = complaintRepository.save(c);
        text(c, "Response to complaint " + c.getComplaintNo() + ": " + truncate(resolution.trim(), 300) + " Reply in the app to accept it or escalate.");
        return c;
    }

    @Transactional
    public ComplaintRemedy proposeRemedy(UUID complaintId, RemedyRequest r, AuthContext ctx) {
        Complaint c = find(complaintId, ctx);
        requireOpen(c);
        // a waiver defaults to the disputed instalment
        if (r != null && r.type() == ComplaintRemedy.Type.PENALTY_WAIVER && r.targetId() == null && c.getDisputedInstalmentId() != null) {
            r = new RemedyRequest(r.type(), r.amount(), c.getDisputedInstalmentId(), r.reason());
        }
        if (r == null || r.type() == null || r.amount() == null || r.amount().signum() <= 0 || r.targetId() == null || blank(r.reason())) {
            throw new AfriException("Give the kind of remedy, a positive amount, the account or instalment and the reason", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.type() == ComplaintRemedy.Type.REFUND && !c.getCustomerId().equals(savingsDirectory.customerOf(c.getTenantId(), r.targetId()))) {
            throw new AfriException("A refund goes to the complainant's own savings account", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.type() == ComplaintRemedy.Type.PENALTY_WAIVER) {
            LoanInstalment i = instalmentRepository.findById(r.targetId()).orElseThrow(() -> new AfriException("Instalment not found", ResponseEnum.NOT_FOUND));
            if (r.amount().compareTo(i.penaltyOutstanding()) > 0) throw new AfriException("At most the unpaid penalties of " + i.penaltyOutstanding().toPlainString() + " are waived", ResponseEnum.VALIDATION_ERROR);
        }
        ComplaintRemedy m = new ComplaintRemedy();
        m.setComplaintId(c.getId());
        m.setType(r.type());
        m.setAmount(r.amount());
        m.setTargetId(r.targetId());
        m.setReason(r.reason().trim());
        m.setProposedBy(ctx.userId());
        m.setCreatedBy(ctx.userId());
        return remedyRepository.save(m);
    }

    /** By someone other than who proposed it: the refund paid in (Dr customer refunds and compensation) or the penalties waived. */
    @Transactional
    public ComplaintRemedy decideRemedy(UUID remedyId, boolean approve, AuthContext ctx) {
        ComplaintRemedy m = remedyRepository.findById(remedyId).orElseThrow(() -> new AfriException("Remedy not found", ResponseEnum.NOT_FOUND));
        Complaint c = find(m.getComplaintId(), ctx);
        if (m.getStatus() != ComplaintRemedy.Status.PROPOSED) throw new AfriException("The remedy is " + m.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(m.getProposedBy(), ctx.userId());
        m.setDecidedBy(ctx.userId());
        if (!approve) {
            m.setStatus(ComplaintRemedy.Status.REJECTED);
            return remedyRepository.save(m);
        }
        if (m.getType() == ComplaintRemedy.Type.REFUND) {
            glAccounts.ensureDefaultAccount(c.getTenantId(), COMPENSATION, ctx.userId());
            m.setTransactionId(savingsService.deposit(m.getTargetId(), new TransactionRequest(m.getAmount(), tz.com.microfinace.savings.entities.Channel.COMPENSATION,
                    c.getComplaintNo(), "Refund on complaint " + c.getComplaintNo() + ": " + m.getReason(), null, null, null, null), "COMPLAINT_REFUND:" + m.getId(), ctx).getId());
        } else {
            LoanInstalment i = instalmentRepository.findById(m.getTargetId()).orElseThrow();
            if (m.getAmount().compareTo(i.penaltyOutstanding()) > 0) throw new AfriException("Only " + i.penaltyOutstanding().toPlainString() + " of penalties is unpaid now", ResponseEnum.VALIDATION_ERROR);
            i.setPenaltyDue(i.getPenaltyDue().subtract(m.getAmount())); // penalties are income when paid: waiving an unpaid one posts nothing
            instalmentRepository.save(i);
        }
        m.setStatus(ComplaintRemedy.Status.APPLIED);
        return remedyRepository.save(m);
    }

    /** Closed with its root cause; a disputed instalment draws penalties again. */
    @Transactional
    public Complaint close(UUID complaintId, Complaint.RootCause rootCause, String response, AuthContext ctx) {
        Complaint c = find(complaintId, ctx);
        requireOpen(c);
        if (rootCause == null) throw new AfriException("Give the root cause", ResponseEnum.VALIDATION_ERROR);
        if (blank(response) && blank(c.getProposedResolution())) throw new AfriException("Record the response given to the customer", ResponseEnum.VALIDATION_ERROR);
        if (remedyRepository.findByComplaintIdOrderByCreatedAt(c.getId()).stream().anyMatch(m -> m.getStatus() == ComplaintRemedy.Status.PROPOSED)) {
            throw new AfriException("A refund or waiver is waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        resumePenalties(c);
        LocalDateTime now = LocalDateTime.now();
        c.setRootCause(rootCause);
        c.setResponse(blank(response) ? c.getProposedResolution() : response.trim());
        c.setStatus(Complaint.Status.RESOLVED);
        c.setResolvedBy(ctx.userId());
        c.setResolvedAt(now);
        c.setWithinSla(!now.isAfter(c.getDueAt()));
        return complaintRepository.save(c);
    }

    @Transactional(readOnly = true)
    public List<ComplaintView> queue(Boolean regulatorOnly, AuthContext ctx) {
        LocalDateTime now = LocalDateTime.now();
        return complaintRepository.findByTenantIdAndStatusInOrderByDueAt(requireTenant(ctx), OPEN).stream()
                .filter(c -> !Boolean.TRUE.equals(regulatorOnly) || (c.getSource() != null && c.getSource() != Complaint.Source.CUSTOMER))
                .map(c -> new ComplaintView(c, List.of(), List.of(), now.isAfter(c.getDueAt()))).toList();
    }

    @Transactional(readOnly = true)
    public ComplaintView get(UUID id, AuthContext ctx) {
        Complaint c = find(id, ctx);
        return new ComplaintView(c, noteRepository.findByComplaintIdOrderByCreatedAt(c.getId()), remedyRepository.findByComplaintIdOrderByCreatedAt(c.getId()),
                OPEN.contains(c.getStatus()) && LocalDateTime.now().isAfter(c.getDueAt()));
    }

    /** Root causes, resolution within SLA, repeat complainants, complaints per 1,000 customers, open regulator cases. */
    @Transactional(readOnly = true)
    public Map<String, Object> analytics(LocalDate from, LocalDate to, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate f = from == null ? LocalDate.now().withDayOfMonth(1) : from, t = to == null ? LocalDate.now() : to;
        List<Complaint> all = complaintRepository.findByTenantIdAndCreatedAtBetween(tenantId, f.atStartOfDay(), t.plusDays(1).atStartOfDay());
        List<Complaint> closed = all.stream().filter(c -> c.getStatus() == Complaint.Status.RESOLVED).toList();
        long within = closed.stream().filter(c -> Boolean.TRUE.equals(c.getWithinSla()) || (c.getWithinSla() == null && c.getResolvedAt() != null && !c.getResolvedAt().isAfter(c.getDueAt()))).count();
        Map<UUID, Long> perCustomer = all.stream().collect(Collectors.groupingBy(Complaint::getCustomerId, Collectors.counting()));
        Long customers = entityManager.createQuery("select count(c) from Customer c where c.tenantId = :t and c.status = tz.com.microfinace.customer.entities.CustomerStatus.ACTIVE", Long.class)
                .setParameter("t", tenantId).getSingleResult();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", f);
        out.put("to", t);
        out.put("complaints", all.size());
        out.put("closed", closed.size());
        out.put("withinSlaPercent", closed.isEmpty() ? null : BigDecimal.valueOf(within * 100).divide(BigDecimal.valueOf(closed.size()), 1, RoundingMode.HALF_UP));
        out.put("repeatComplainants", perCustomer.values().stream().filter(n -> n > 1).count());
        out.put("perThousandCustomers", customers == null || customers == 0 ? null : BigDecimal.valueOf(all.size() * 1000L).divide(BigDecimal.valueOf(customers), 2, RoundingMode.HALF_UP));
        out.put("byCategory", new TreeMap<>(all.stream().collect(Collectors.groupingBy(Complaint::getCategory, Collectors.counting()))));
        out.put("byRootCause", new TreeMap<>(closed.stream().filter(c -> c.getRootCause() != null).collect(Collectors.groupingBy(c -> c.getRootCause().name(), Collectors.counting()))));
        out.put("openRegulatorCases", complaintRepository.findByTenantIdAndStatusInOrderByDueAt(tenantId, OPEN).stream()
                .filter(c -> c.getSource() != null && c.getSource() != Complaint.Source.CUSTOMER).map(c -> c.getComplaintNo() + " (" + c.getSource() + " " + c.getExternalReference()
                        + ", due " + c.getExternalDeadline() + ")").toList());
        return out;
    }

    // ---------------------------------------------------------------- the customer (app)

    /** The customer accepts the proposed resolution (closing waits for staff's root cause) or escalates it. */
    @Transactional
    public Complaint respond(UUID tenantId, UUID customerId, UUID complaintId, boolean accept, String reason) {
        Complaint c = complaintRepository.findByIdAndTenantId(complaintId, tenantId).filter(x -> x.getCustomerId().equals(customerId))
                .orElseThrow(() -> new AfriException("Complaint not found", ResponseEnum.NOT_FOUND));
        if (!OPEN.contains(c.getStatus())) throw new AfriException("The complaint is closed", ResponseEnum.VALIDATION_ERROR);
        if (accept) {
            if (c.getStatus() != Complaint.Status.PROPOSED) throw new AfriException("No resolution has been offered yet", ResponseEnum.VALIDATION_ERROR);
            c.setCustomerConfirmed(true);
        } else {
            if (blank(reason)) throw new AfriException("Tell us why you are not satisfied", ResponseEnum.VALIDATION_ERROR);
            c.setCustomerConfirmed(false);
            c.setStatus(Complaint.Status.ESCALATED);
            c.setEscalatedAt(LocalDateTime.now());
            c.setEscalationReason(reason.trim());
            if (c.getSeverity() == Complaint.Severity.LOW || c.getSeverity() == Complaint.Severity.MEDIUM || c.getSeverity() == null) c.setSeverity(Complaint.Severity.HIGH);
            c.setDueAt(due(c, LocalDateTime.now()));
            log.info("COMPLAINT_ESCALATED {} by the customer: {}", c.getComplaintNo(), reason);
        }
        return complaintRepository.save(c);
    }

    // ---------------------------------------------------------------- helpers

    /** The SLA of the severity, or the regulator's deadline when that comes first. */
    static LocalDateTime due(Complaint c, LocalDateTime from) {
        LocalDateTime sla = from.plusDays(SLA_DAYS.getOrDefault(c.getSeverity() == null ? Complaint.Severity.MEDIUM : c.getSeverity(), 10));
        if (c.getExternalDeadline() != null && c.getExternalDeadline().atTime(17, 0).isBefore(sla)) return c.getExternalDeadline().atTime(17, 0);
        return sla;
    }

    private void dispute(Complaint c, UUID instalmentId, BigDecimal amount) {
        LoanInstalment i = instalmentRepository.findById(instalmentId).orElseThrow(() -> new AfriException("Instalment not found", ResponseEnum.NOT_FOUND));
        UUID owner = entityManager.createQuery("select l.customerId from Loan l where l.id = :id and l.tenantId = :t", UUID.class)
                .setParameter("id", i.getLoanId()).setParameter("t", c.getTenantId()).getResultList().stream().findFirst().orElse(null);
        if (!c.getCustomerId().equals(owner)) throw new AfriException("The disputed instalment is not on the complainant's loan", ResponseEnum.VALIDATION_ERROR);
        c.setDisputedInstalmentId(i.getId());
        c.setDisputedAmount(amount);
        c.setLinkedType("LOAN");
        c.setLinkedId(i.getLoanId());
        i.setPenaltyPaused(true); // BP-43 step 4: no penalties on a disputed instalment while the dispute is open
        instalmentRepository.save(i);
    }

    private void resumePenalties(Complaint c) {
        if (c.getDisputedInstalmentId() == null) return;
        instalmentRepository.findById(c.getDisputedInstalmentId()).ifPresent(i -> {
            i.setPenaltyPaused(null);
            instalmentRepository.save(i);
        });
    }

    private void acknowledge(Complaint c) {
        text(c, "We received your complaint " + c.getComplaintNo() + " and will answer by " + c.getDueAt().format(DateTimeFormatter.ofPattern("d MMM yyyy")) + ".");
    }

    private void text(Complaint c, String message) {
        if (sms == null || !sms.configured()) return;
        try {
            String phone = customerService.getContact(c.getTenantId(), c.getCustomerId()).phone();
            if (phone != null) sms.send(phone, message);
        } catch (RuntimeException e) {
            log.warn("Complaint SMS for {} not sent: {}", c.getComplaintNo(), e.getMessage());
        }
    }

    private void requireOpen(Complaint c) {
        if (!OPEN.contains(c.getStatus())) throw new AfriException("The complaint is closed", ResponseEnum.VALIDATION_ERROR);
    }

    private Complaint find(UUID id, AuthContext ctx) {
        return complaintRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Complaint not found", ResponseEnum.NOT_FOUND));
    }

    private static String truncate(String s, int n) {
        return s == null || s.length() <= n ? s : s.substring(0, n);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
