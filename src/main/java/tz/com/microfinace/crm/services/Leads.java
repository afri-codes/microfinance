package tz.com.microfinace.crm.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.crm.entities.Lead;
import tz.com.microfinace.crm.repositories.LeadRepository;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.customer.services.PhoneNumbers;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Leads to customers (BP-06). A lead is captured with its source and referrer, checked against customers and open leads
 * by phone and national ID, assigned to the branch's loan officer with the fewest open leads and acknowledged by SMS;
 * the officer qualifies or disqualifies it with a reason, and converts it once the customer is onboarded (BP-07),
 * keeping the referrer. KPIs: conversion rate by source and campaign.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Leads {
    static final Set<Lead.Status> OPEN = EnumSet.of(Lead.Status.NEW, Lead.Status.CONTACTED, Lead.Status.QUALIFIED);

    private final LeadRepository leadRepository;
    private final CustomerService customerService;
    private final TenantService tenantService;
    @Autowired(required = false)
    private OfferSms sms;
    @PersistenceContext
    private EntityManager entityManager;

    public record LeadRequest(String fullName, String phone, String idNumber, String location, UUID branchId, String productInterest, Lead.Source source,
                              String campaign, UUID referrerCustomerId) {
    }

    public record Qualification(Boolean qualified, BigDecimal estimatedMonthlyIncome, String note, String reason) {
    }

    // ---------------------------------------------------------------- capture and assignment

    @Transactional
    public Lead capture(LeadRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || blank(r.fullName()) || blank(r.phone()) || r.branchId() == null || r.source() == null) {
            throw new AfriException("Give the name, phone, branch and where the lead came from", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.source() == Lead.Source.REFERRAL && r.referrerCustomerId() == null) throw new AfriException("A referral names the referring customer", ResponseEnum.VALIDATION_ERROR);
        if (r.source() == Lead.Source.CAMPAIGN && blank(r.campaign())) throw new AfriException("Name the campaign", ResponseEnum.VALIDATION_ERROR);
        String phone = PhoneNumbers.normalize(r.phone(), tenantService.getTenant(tenantId).getCountryCode());
        // duplicate check (BP-06 step 1): an existing customer, or a lead already being worked
        customerService.activeIdByPhone(tenantId, phone).ifPresent(id -> {
            throw new AfriException("This phone belongs to an existing customer: serve them as a customer", ResponseEnum.VALIDATION_ERROR);
        });
        String phoneIndex = Customer.blindIndex(tenantId, "leadPhone", phone);
        String idIndex = blank(r.idNumber()) ? null : Customer.blindIndex(tenantId, "idNumber", r.idNumber().trim());
        if (idIndex != null && entityManager.createQuery("select count(c) from Customer c where c.tenantId = :t and c.idNumberIndex = :i"
                + " and c.status <> tz.com.microfinace.customer.entities.CustomerStatus.CLOSED", Long.class).setParameter("t", tenantId).setParameter("i", idIndex).getSingleResult() > 0) {
            throw new AfriException("This national ID belongs to an existing customer", ResponseEnum.VALIDATION_ERROR);
        }
        List<Lead> open = new ArrayList<>(leadRepository.findByTenantIdAndPhoneIndexAndStatusIn(tenantId, phoneIndex, OPEN));
        if (idIndex != null) open.addAll(leadRepository.findByTenantIdAndIdNumberIndexAndStatusIn(tenantId, Customer.blindIndex(tenantId, "leadId", r.idNumber().trim()), OPEN));
        if (!open.isEmpty()) throw new AfriException("Lead " + open.get(0).getLeadNo() + " for this person is already being worked", ResponseEnum.VALIDATION_ERROR);
        Lead l = new Lead();
        l.setTenantId(tenantId);
        l.setLeadNo(DocumentNumbers.next("LD", no -> leadRepository.existsByTenantIdAndLeadNo(tenantId, no)));
        l.setFullName(r.fullName().trim());
        l.setPhone(phone);
        l.setPhoneIndex(phoneIndex);
        l.setIdNumberIndex(idIndex == null ? null : Customer.blindIndex(tenantId, "leadId", r.idNumber().trim()));
        l.setLocation(blank(r.location()) ? null : r.location().trim());
        l.setBranchId(r.branchId());
        l.setProductInterest(blank(r.productInterest()) ? null : r.productInterest().trim());
        l.setSource(r.source());
        l.setCampaign(blank(r.campaign()) ? null : r.campaign().trim());
        l.setReferrerCustomerId(r.referrerCustomerId());
        UUID officer = leastBusyOfficer(tenantId, r.branchId());
        l.setAssignedTo(officer != null ? officer : ctx.userId()); // no officer profile at the branch: whoever captured it works it
        l.setCreatedBy(ctx.userId());
        l = leadRepository.save(l);
        if (sms != null && sms.configured()) {
            try {
                sms.send(phone, "Thank you for your interest. A loan officer will call you soon (reference " + l.getLeadNo() + ").");
                l.setAcknowledged(true);
            } catch (RuntimeException e) {
                log.warn("Lead acknowledgement {} not sent: {}", l.getLeadNo(), e.getMessage());
            }
        }
        return l;
    }

    /** Territory is the branch; workload is open leads: the branch's active loan officer with the fewest. */
    UUID leastBusyOfficer(UUID tenantId, UUID branchId) {
        List<UUID> officers = entityManager.createQuery("select s.userId from StaffProfile s where s.tenantId = :t and s.orgUnitId = :b"
                        + " and s.staffFunction = tz.com.microfinace.fieldOps.entities.StaffFunction.LOAN_OFFICER"
                        + " and s.status = tz.com.microfinace.fieldOps.entities.StaffStatus.ACTIVE", UUID.class)
                .setParameter("t", tenantId).setParameter("b", branchId).getResultList();
        return officers.stream().filter(Objects::nonNull).min(Comparator.comparingLong((UUID o) -> leadRepository.countByTenantIdAndAssignedToAndStatusIn(tenantId, o, OPEN))
                .thenComparing(UUID::toString)).orElse(null);
    }

    @Transactional
    public Lead assign(UUID id, UUID officer, AuthContext ctx) {
        Lead l = open(id, ctx);
        if (officer == null) throw new AfriException("Give the officer", ResponseEnum.VALIDATION_ERROR);
        l.setAssignedTo(officer);
        return leadRepository.save(l);
    }

    @Transactional
    public Lead contacted(UUID id, String note, AuthContext ctx) {
        Lead l = open(id, ctx);
        if (l.getStatus() == Lead.Status.NEW) l.setStatus(Lead.Status.CONTACTED);
        if (!blank(note)) l.setQualificationNote(note.trim());
        return leadRepository.save(l);
    }

    /** Needs, rough income and an eligibility pre-check: qualified, or disqualified with the reason. */
    @Transactional
    public Lead qualify(UUID id, Qualification r, AuthContext ctx) {
        Lead l = open(id, ctx);
        if (r == null || r.qualified() == null) throw new AfriException("Say whether the lead qualifies", ResponseEnum.VALIDATION_ERROR);
        if (!r.qualified() && blank(r.reason())) throw new AfriException("Give the reason it does not qualify", ResponseEnum.VALIDATION_ERROR);
        l.setStatus(r.qualified() ? Lead.Status.QUALIFIED : Lead.Status.DISQUALIFIED);
        l.setEstimatedMonthlyIncome(r.estimatedMonthlyIncome());
        if (!blank(r.note())) l.setQualificationNote(r.note().trim());
        l.setDisqualifyReason(r.qualified() ? null : r.reason().trim());
        return leadRepository.save(l);
    }

    /** The customer onboarded from the lead (BP-07): the same person, by phone; the referrer stays on the lead. */
    @Transactional
    public Lead convert(UUID id, UUID customerId, AuthContext ctx) {
        Lead l = open(id, ctx);
        if (l.getStatus() != Lead.Status.QUALIFIED) throw new AfriException("Qualify the lead before converting it", ResponseEnum.VALIDATION_ERROR);
        if (customerId == null) throw new AfriException("Give the customer onboarded from the lead", ResponseEnum.VALIDATION_ERROR);
        UUID byPhone = customerService.activeIdByPhone(l.getTenantId(), l.getPhone()).orElse(null);
        if (!customerId.equals(byPhone)) throw new AfriException("That customer does not have the lead's phone " + mask(l.getPhone()), ResponseEnum.VALIDATION_ERROR);
        l.setCustomerId(customerId);
        l.setConvertedAt(LocalDateTime.now());
        l.setStatus(Lead.Status.CONVERTED);
        return leadRepository.save(l);
    }

    @Transactional(readOnly = true)
    public List<Lead> leads(Lead.Status status, Boolean mine, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return leadRepository.findTop200ByTenantIdAndStatusInOrderByCreatedAtDesc(tenantId, status == null ? EnumSet.allOf(Lead.Status.class) : EnumSet.of(status)).stream()
                .filter(l -> !Boolean.TRUE.equals(mine) || ctx.userId().equals(l.getAssignedTo())).toList();
    }

    /** Lead-to-customer conversion overall, by source and by campaign; referrers with converted referrals. */
    @Transactional(readOnly = true)
    public Map<String, Object> kpis(LocalDate from, LocalDate to, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate f = from == null ? LocalDate.now().minusDays(90) : from, t = to == null ? LocalDate.now() : to;
        List<Lead> all = leadRepository.findByTenantIdAndCreatedAtBetween(tenantId, f.atStartOfDay(), t.plusDays(1).atStartOfDay());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", f);
        out.put("to", t);
        out.put("overall", rate(all));
        out.put("bySource", all.stream().collect(Collectors.groupingBy(l -> l.getSource().name(), TreeMap::new, Collectors.collectingAndThen(Collectors.toList(), Leads::rate))));
        out.put("byCampaign", all.stream().filter(l -> l.getCampaign() != null)
                .collect(Collectors.groupingBy(Lead::getCampaign, TreeMap::new, Collectors.collectingAndThen(Collectors.toList(), Leads::rate))));
        out.put("referralsConverted", all.stream().filter(l -> l.getReferrerCustomerId() != null && l.getStatus() == Lead.Status.CONVERTED)
                .collect(Collectors.groupingBy(l -> l.getReferrerCustomerId().toString(), Collectors.counting())));
        out.put("disqualifiedReasons", all.stream().filter(l -> l.getDisqualifyReason() != null).collect(Collectors.groupingBy(Lead::getDisqualifyReason, TreeMap::new, Collectors.counting())));
        return out;
    }

    static Map<String, Object> rate(List<Lead> leads) {
        long converted = leads.stream().filter(l -> l.getStatus() == Lead.Status.CONVERTED).count();
        return Map.of("leads", leads.size(), "converted", converted, "conversionPercent",
                leads.isEmpty() ? BigDecimal.ZERO : BigDecimal.valueOf(converted * 100).divide(BigDecimal.valueOf(leads.size()), 1, RoundingMode.HALF_UP));
    }

    private Lead open(UUID id, AuthContext ctx) {
        Lead l = leadRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Lead not found", ResponseEnum.NOT_FOUND));
        if (!OPEN.contains(l.getStatus())) throw new AfriException("The lead is " + l.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return l;
    }

    private static String mask(String phone) {
        return phone == null || phone.length() < 4 ? "" : "***" + phone.substring(phone.length() - 3);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
