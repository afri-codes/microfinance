package tz.com.microfinace.fieldApp.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldApp.entities.*;
import tz.com.microfinace.fieldApp.repositories.*;
import tz.com.microfinace.groups.entities.CustomerGroup;
import tz.com.microfinace.groups.services.GroupService;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static tz.com.microfinace.fieldApp.services.DeviceService.tenant;

/**
 * The officer's day (BP-31): GPS check-in and the route plan; visits; the cash the officer holds against the limit;
 * the end-of-day handover to the teller or bank, its variance reviewed by a supervisor (FR-FLD-05); and the fraud
 * checks on where collections happen.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FieldService {
    static final String SHORTAGES = "1310", OVERAGES = "2430";

    private final FieldSettingsRepository settingsRepository;
    private final OfficerDayRepository dayRepository;
    private final FieldVisitRepository visitRepository;
    private final FieldCashEntryRepository cashRepository;
    private final CashHandoverRepository handoverRepository;
    private final FieldAlertRepository alertRepository;
    private final DeviceService devices;
    private final CustomerService customerService;
    private final LoanPortfolio loanPortfolio;
    private final GroupService groupService;
    private final LoanBook loanBook;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final TellerCash tellerCash;
    private final TenantService tenantService;

    public record VisitRequest(String deviceId, String clientId, UUID customerId, UUID groupId, BigDecimal latitude, BigDecimal longitude, String outcome,
                               String notes, List<UUID> photoFileIds) {
    }

    public record CashPosition(UUID officerId, String currency, BigDecimal cashInHand, BigDecimal limit, boolean overLimit, boolean handoverPending) {
    }

    public record HandoverRequest(BigDecimal declared, Channel channel, String reference) {
    }

    // ---------------------------------------------------------------- settings

    @Transactional(readOnly = true)
    public FieldSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            FieldSettings s = new FieldSettings();
            s.setTenantId(tenantId);
            return s;
        });
    }

    @Transactional
    public FieldSettings updateSettings(FieldSettings r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (r.getCashInHandLimit() == null || r.getCashInHandLimit().signum() <= 0) throw new AfriException("Give the cash-in-hand limit", ResponseEnum.VALIDATION_ERROR);
        if (r.getOfflineExpiryHours() < 1 || r.getOfflineExpiryHours() > 168) throw new AfriException("Offline data expires after 1 to 168 hours", ResponseEnum.VALIDATION_ERROR);
        FieldSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            FieldSettings f = new FieldSettings();
            f.setTenantId(tenantId);
            f.setCreatedBy(ctx.userId());
            return f;
        });
        s.setCashInHandLimit(r.getCashInHandLimit());
        s.setOfflineExpiryHours(r.getOfflineExpiryHours());
        s.setClusterCollections(Math.max(2, r.getClusterCollections()));
        s.setClusterRadiusMeters(Math.max(5, r.getClusterRadiusMeters()));
        s.setFarFromClientMeters(Math.max(100, r.getFarFromClientMeters()));
        s.setUpdatedBy(ctx.userId());
        return settingsRepository.save(s);
    }

    // ---------------------------------------------------------------- the day

    /** Start of day (BP-31 step 1): the GPS check-in from a bound device; the route plan comes with it. */
    @Transactional
    public OfficerDay checkIn(String deviceId, BigDecimal latitude, BigDecimal longitude, AuthContext ctx) {
        devices.requireActive(deviceId, ctx);
        if (latitude == null || longitude == null) throw new AfriException("The check-in needs the GPS position", ResponseEnum.VALIDATION_ERROR);
        OfficerDay d = day(tenant(ctx), ctx.userId(), LocalDate.now());
        if (d.getCheckedInAt() == null) {
            d.setCheckedInAt(LocalDateTime.now());
            d.setCheckInDevice(deviceId);
            d.setLatitude(latitude);
            d.setLongitude(longitude);
        }
        return dayRepository.save(d);
    }

    @Transactional
    public OfficerDay route(LocalDate date, AuthContext ctx) {
        return day(tenant(ctx), ctx.userId(), date == null ? LocalDate.now() : date);
    }

    /**
     * The route plan (FR-FLD-03): the officer's customers with an instalment due that day or in arrears, and the
     * officer's groups that meet that day. Built once a day; yesterday's stops not visited become missed visits.
     */
    OfficerDay day(UUID tenantId, UUID officerId, LocalDate date) {
        return dayRepository.findByTenantIdAndOfficerIdAndPlanDate(tenantId, officerId, date).orElseGet(() -> {
            flagMissed(tenantId, officerId, date.minusDays(1));
            OfficerDay d = new OfficerDay();
            d.setTenantId(tenantId);
            d.setOfficerId(officerId);
            d.setPlanDate(date);
            d.setCreatedBy(officerId);
            Map<UUID, CustomerProductView> mine = new LinkedHashMap<>();
            customerService.openByOfficer(tenantId, officerId).forEach(c -> mine.put(c.id(), c));
            Set<UUID> planned = new HashSet<>();
            for (LoanPortfolio.Overdue o : loanPortfolio.overdueLoans(tenantId)) {
                if ((officerId.equals(o.officerId()) || mine.containsKey(o.customerId())) && planned.add(o.customerId())) {
                    d.getStops().add(new RouteStop(o.customerId(), null, "ARREARS", name(mine, o.customerId()) + " " + o.loanNo() + " " + o.dpd() + " days late",
                            o.amountOverdue(), false));
                }
            }
            for (LoanPortfolio.DueInstalment due : loanPortfolio.unpaidDueOn(tenantId, date)) {
                if (mine.containsKey(due.customerId()) && planned.add(due.customerId())) {
                    d.getStops().add(new RouteStop(due.customerId(), null, "DUE_TODAY", name(mine, due.customerId()) + " " + due.loanNo(), due.amountDue(), false));
                }
            }
            for (CustomerGroup g : groupService.officerGroups(tenantId, officerId)) {
                if (date.getDayOfWeek() == g.getMeetingDay()) {
                    d.getStops().add(new RouteStop(null, g.getId(), "GROUP_MEETING", g.getName() + (g.getMeetingPlace() == null ? "" : " at " + g.getMeetingPlace()), null, false));
                }
            }
            return dayRepository.save(d);
        });
    }

    private void flagMissed(UUID tenantId, UUID officerId, LocalDate date) {
        dayRepository.findByTenantIdAndOfficerIdAndPlanDate(tenantId, officerId, date).ifPresent(d -> {
            List<String> missed = d.getStops().stream().filter(s -> !s.isVisited()).map(RouteStop::getLabel).toList();
            if (!missed.isEmpty()) {
                alert(tenantId, officerId, FieldAlert.Kind.MISSED_VISIT, "MISSED:" + d.getId(), date,
                        missed.size() + " planned visit(s) not made on " + date + ": " + String.join("; ", missed.stream().limit(10).toList()));
            }
        });
    }

    // ---------------------------------------------------------------- visits

    @Transactional
    public FieldVisit checkInVisit(VisitRequest r, AuthContext ctx) {
        devices.requireActive(r.deviceId(), ctx);
        return visitIn(tenant(ctx), ctx.userId(), r, LocalDateTime.now());
    }

    FieldVisit visitIn(UUID tenantId, UUID officerId, VisitRequest r, LocalDateTime at) {
        if (r.customerId() == null && r.groupId() == null) throw new AfriException("A visit is to a customer or a group", ResponseEnum.VALIDATION_ERROR);
        if (r.latitude() == null || r.longitude() == null) throw new AfriException("A visit is geo-tagged", ResponseEnum.VALIDATION_ERROR);
        if (r.clientId() != null) {
            Optional<FieldVisit> again = visitRepository.findFirstByTenantIdAndClientId(tenantId, r.clientId());
            if (again.isPresent()) return again.get();
        }
        FieldVisit v = new FieldVisit();
        v.setTenantId(tenantId);
        v.setOfficerId(officerId);
        v.setDeviceId(r.deviceId());
        v.setClientId(r.clientId());
        v.setCustomerId(r.customerId());
        v.setGroupId(r.groupId());
        v.setCheckInAt(at);
        v.setInLat(r.latitude());
        v.setInLon(r.longitude());
        v.setNotes(r.notes());
        v.setCreatedBy(officerId);
        v = visitRepository.save(v);
        dayRepository.findByTenantIdAndOfficerIdAndPlanDate(tenantId, officerId, at.toLocalDate()).ifPresent(d -> {
            d.getStops().stream().filter(s -> Objects.equals(s.getCustomerId(), r.customerId()) && r.customerId() != null
                    || Objects.equals(s.getGroupId(), r.groupId()) && r.groupId() != null).forEach(s -> s.setVisited(true));
            dayRepository.save(d);
        });
        return v;
    }

    @Transactional
    public FieldVisit checkOutVisit(UUID visitId, VisitRequest r, AuthContext ctx) {
        devices.requireActive(r.deviceId(), ctx);
        FieldVisit v = visitRepository.findByIdAndTenantId(visitId, tenant(ctx)).orElseThrow(() -> new AfriException("Visit not found", ResponseEnum.NOT_FOUND));
        return visitOut(v, ctx.userId(), r, LocalDateTime.now());
    }

    FieldVisit visitOut(FieldVisit v, UUID officerId, VisitRequest r, LocalDateTime at) {
        if (!v.getOfficerId().equals(officerId)) throw new AfriException("Not your visit", ResponseEnum.FORBIDDEN);
        if (v.getCheckOutAt() != null) return v;
        v.setCheckOutAt(at);
        v.setOutLat(r.latitude());
        v.setOutLon(r.longitude());
        v.setOutcome(r.outcome());
        if (r.notes() != null) v.setNotes(r.notes());
        if (r.photoFileIds() != null && !r.photoFileIds().isEmpty()) v.setPhotoFileIds(String.join(",", r.photoFileIds().stream().map(UUID::toString).toList()));
        return visitRepository.save(v);
    }

    // ---------------------------------------------------------------- cash in hand

    @Transactional(readOnly = true)
    public CashPosition position(UUID officerId, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        UUID who = officerId == null ? ctx.userId() : officerId;
        String ccy = baseCurrency(tenantId);
        BigDecimal held = cashRepository.cashInHand(tenantId, who, ccy);
        BigDecimal limit = settings(tenantId).getCashInHandLimit();
        return new CashPosition(who, ccy, held, limit, held.compareTo(limit) > 0, handoverRepository.existsByTenantIdAndOfficerIdAndStatus(tenantId, who, CashHandover.Status.PENDING));
    }

    /** Records cash taken in the field and runs the controls on it (limit, place). */
    FieldCashEntry collected(UUID tenantId, UUID officerId, UUID branchId, String currency, FieldCashEntry.Kind kind, BigDecimal amount, UUID customerId,
                             String receiptNo, String deviceId, LocalDateTime at, BigDecimal lat, BigDecimal lon, String reference) {
        FieldSettings s = settings(tenantId);
        BigDecimal before = cashRepository.cashInHand(tenantId, officerId, currency);
        FieldCashEntry e = new FieldCashEntry();
        e.setTenantId(tenantId);
        e.setOfficerId(officerId);
        e.setBranchId(branchId);
        e.setCurrency(currency);
        e.setKind(kind);
        e.setAmount(amount);
        e.setCustomerId(customerId);
        e.setReceiptNo(receiptNo);
        e.setDeviceId(deviceId);
        e.setOccurredAt(at);
        e.setLatitude(lat);
        e.setLongitude(lon);
        e.setReference(reference);
        e.setCreatedBy(officerId);
        e = cashRepository.save(e);
        BigDecimal after = before.add(amount);
        if (after.compareTo(s.getCashInHandLimit()) > 0) {
            alert(tenantId, officerId, FieldAlert.Kind.CASH_OVER_LIMIT, "LIMIT:" + officerId + ":" + at.toLocalDate(), at.toLocalDate(),
                    "Holds " + currency + " " + after.toPlainString() + " in the field, above the limit of " + s.getCashInHandLimit().toPlainString()
                            + "; collected " + receiptNo + " before handing over");
        }
        if (lat != null && lon != null) placeChecks(s, e);
        return e;
    }

    /** Fraud checks (BP-31 controls): many customers paid at one point the same day; a payment far from where the customer was visited before. */
    private void placeChecks(FieldSettings s, FieldCashEntry e) {
        LocalDateTime from = e.getOccurredAt().toLocalDate().atStartOfDay();
        List<FieldCashEntry> same = cashRepository.findByTenantIdAndOfficerIdAndOccurredAtBetween(e.getTenantId(), e.getOfficerId(), from, from.plusDays(1)).stream()
                .filter(x -> x.getLatitude() != null && x.getCustomerId() != null && distance(x.getLatitude(), x.getLongitude(), e.getLatitude(), e.getLongitude()) <= s.getClusterRadiusMeters())
                .toList();
        long customers = same.stream().map(FieldCashEntry::getCustomerId).distinct().count();
        if (customers >= s.getClusterCollections()) {
            alert(e.getTenantId(), e.getOfficerId(), FieldAlert.Kind.GPS_CLUSTER, "CLUSTER:" + e.getOfficerId() + ":" + e.getOccurredAt().toLocalDate() + ":"
                    + e.getLatitude().setScale(3, java.math.RoundingMode.HALF_UP) + "," + e.getLongitude().setScale(3, java.math.RoundingMode.HALF_UP), e.getOccurredAt().toLocalDate(),
                    customers + " different customers paid within " + s.getClusterRadiusMeters() + " m of " + e.getLatitude() + "," + e.getLongitude() + " on "
                            + e.getOccurredAt().toLocalDate() + " (receipts " + String.join(", ", same.stream().map(FieldCashEntry::getReceiptNo).filter(Objects::nonNull).toList()) + ")");
        }
        if (e.getCustomerId() != null) {
            visitRepository.findFirstByTenantIdAndCustomerIdAndInLatIsNotNullOrderByCheckInAt(e.getTenantId(), e.getCustomerId()).ifPresent(v -> {
                double d = distance(v.getInLat(), v.getInLon(), e.getLatitude(), e.getLongitude());
                if (d > s.getFarFromClientMeters()) {
                    alert(e.getTenantId(), e.getOfficerId(), FieldAlert.Kind.FAR_FROM_CLIENT, "FAR:" + e.getId(), e.getOccurredAt().toLocalDate(),
                            "Receipt " + e.getReceiptNo() + " was taken " + Math.round(d) + " m from where the customer was first visited");
                }
            });
        }
    }

    // ---------------------------------------------------------------- handover (FR-FLD-05)

    @Transactional
    public CashHandover handover(HandoverRequest r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (r == null || r.declared() == null || r.declared().signum() <= 0 || r.channel() == null) throw new AfriException("Give the amount and channel", ResponseEnum.VALIDATION_ERROR);
        if (r.channel() != Channel.CASH && r.channel() != Channel.BANK && r.channel() != Channel.MOBILE_MONEY) {
            throw new AfriException("Cash is handed to a teller (CASH) or deposited to the bank or mobile money", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.channel() != Channel.CASH && (r.reference() == null || r.reference().isBlank())) throw new AfriException("Give the deposit reference", ResponseEnum.VALIDATION_ERROR);
        if (handoverRepository.existsByTenantIdAndOfficerIdAndStatus(tenantId, ctx.userId(), CashHandover.Status.PENDING)) {
            throw new AfriException("A handover is already waiting to be received", ResponseEnum.VALIDATION_ERROR);
        }
        String ccy = baseCurrency(tenantId);
        BigDecimal held = cashRepository.cashInHand(tenantId, ctx.userId(), ccy);
        if (held.signum() <= 0) throw new AfriException("You hold no field collections", ResponseEnum.VALIDATION_ERROR);
        CashHandover h = new CashHandover();
        h.setTenantId(tenantId);
        h.setHandoverNo(DocumentNumbers.next("HO", no -> handoverRepository.existsByTenantIdAndHandoverNo(tenantId, no)));
        h.setOfficerId(ctx.userId());
        h.setBranchId(branchOf(tenantId, ctx.userId()));
        h.setCurrency(ccy);
        h.setExpected(held);
        h.setDeclared(r.declared());
        h.setChannel(r.channel().name());
        h.setReference(r.reference() == null ? null : r.reference().trim());
        h.setCreatedBy(ctx.userId());
        return handoverRepository.save(h);
    }

    /**
     * The teller counts the cash (or confirms the deposit) against the officer's collections (BP-31 step 7):
     * Dr till or bank, Cr cash with field officers; more than expected goes to overage suspense. Any difference
     * goes to the supervisor.
     */
    @Transactional
    public CashHandover receive(UUID id, BigDecimal counted, AuthContext ctx) {
        CashHandover h = handover(id, CashHandover.Status.PENDING, ctx);
        AccessChangeRequest.requireDifferent(h.getOfficerId(), ctx.userId());
        if (counted == null || counted.signum() < 0) throw new AfriException("Give the amount counted", ResponseEnum.VALIDATION_ERROR);
        BigDecimal expected = cashRepository.cashInHand(h.getTenantId(), h.getOfficerId(), h.getCurrency());
        glAccounts.ensureDefaultAccount(h.getTenantId(), LoanBook.FIELD_CASH, ctx.userId());
        BigDecimal toField = counted.min(expected), over = counted.subtract(expected).max(BigDecimal.ZERO);
        if (counted.signum() > 0) {
            LoanBook.ChannelLeg leg = loanBook.channel(h.getTenantId(), h.getBranchId(), Channel.valueOf(h.getChannel()), ctx.userId(), true, counted, h.getCurrency());
            List<PostingService.Line> lines = new ArrayList<>();
            lines.add(PostingService.Line.debit(leg.accountCode(), leg.branchId(), counted));
            if (toField.signum() > 0) lines.add(PostingService.Line.credit(LoanBook.FIELD_CASH, h.getBranchId(), toField));
            if (over.signum() > 0) lines.add(PostingService.Line.credit(OVERAGES, h.getBranchId(), over));
            h.setJournalEntryId(postingService.post(new PostingService.Posting(h.getTenantId(), "FIELD_HANDOVER:" + h.getId(), "FIELD_CASH_HANDOVER", LocalDate.now(),
                    "Field collections handed over " + h.getHandoverNo(), h.getCurrency(), lines, ctx.userId())).getId());
            if (leg.till() != null) tellerCash.record(h.getTenantId(), leg.till(), true, counted, "FIELD_HANDOVER:" + h.getId(), "Field handover " + h.getHandoverNo(), ctx.userId());
            if (toField.signum() > 0) {
                FieldCashEntry e = new FieldCashEntry();
                e.setTenantId(h.getTenantId());
                e.setOfficerId(h.getOfficerId());
                e.setBranchId(h.getBranchId());
                e.setCurrency(h.getCurrency());
                e.setKind(FieldCashEntry.Kind.HANDOVER);
                e.setAmount(toField.negate());
                e.setOccurredAt(LocalDateTime.now());
                e.setReference(h.getHandoverNo());
                e.setHandoverId(h.getId());
                e.setCreatedBy(ctx.userId());
                cashRepository.save(e);
            }
        }
        h.setExpected(expected);
        h.setReceived(counted);
        h.setReceivedBy(ctx.userId());
        h.setReceivedAt(LocalDateTime.now());
        h.setVariance(counted.subtract(expected));
        h.setStatus(h.getVariance().signum() == 0 ? CashHandover.Status.CLOSED : CashHandover.Status.VARIANCE_REVIEW);
        if (h.getVariance().signum() != 0) log.warn("FIELD_CASH_VARIANCE {} officer {}: expected {}, counted {}", h.getHandoverNo(), h.getOfficerId(), expected, counted);
        return handoverRepository.save(h);
    }

    /**
     * The supervisor decides on a difference (BP-31 step 8): a shortage is charged to the officer (Dr shortages,
     * Cr cash with field officers), or investigated (the cash stays against the officer); an overage is accepted.
     */
    @Transactional
    public CashHandover review(UUID id, String decision, String comment, AuthContext ctx) {
        CashHandover h = handover(id, null, ctx);
        if (h.getStatus() != CashHandover.Status.VARIANCE_REVIEW && h.getStatus() != CashHandover.Status.INVESTIGATION) {
            throw new AfriException("The handover is " + h.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        AccessChangeRequest.requireDifferent(h.getOfficerId(), ctx.userId());
        AccessChangeRequest.requireDifferent(h.getReceivedBy(), ctx.userId());
        if (comment == null || comment.isBlank()) throw new AfriException("Record the reason", ResponseEnum.VALIDATION_ERROR);
        switch (decision == null ? "" : decision) {
            case "CHARGE_SHORTAGE" -> {
                if (h.getVariance().signum() >= 0) throw new AfriException("There is no shortage", ResponseEnum.VALIDATION_ERROR);
                BigDecimal amount = h.getVariance().negate();
                postingService.post(new PostingService.Posting(h.getTenantId(), "FIELD_SHORTAGE:" + h.getId(), "FIELD_CASH_SHORTAGE", LocalDate.now(),
                        "Field cash shortage charged to the officer, " + h.getHandoverNo(), h.getCurrency(), List.of(
                        PostingService.Line.debit(SHORTAGES, h.getBranchId(), amount), PostingService.Line.credit(LoanBook.FIELD_CASH, h.getBranchId(), amount)), ctx.userId()));
                FieldCashEntry e = new FieldCashEntry();
                e.setTenantId(h.getTenantId());
                e.setOfficerId(h.getOfficerId());
                e.setBranchId(h.getBranchId());
                e.setCurrency(h.getCurrency());
                e.setKind(FieldCashEntry.Kind.SHORTAGE);
                e.setAmount(h.getVariance());
                e.setOccurredAt(LocalDateTime.now());
                e.setReference(h.getHandoverNo());
                e.setHandoverId(h.getId());
                e.setCreatedBy(ctx.userId());
                cashRepository.save(e);
                h.setStatus(CashHandover.Status.SHORTAGE_CHARGED);
            }
            case "INVESTIGATE" -> h.setStatus(CashHandover.Status.INVESTIGATION);
            case "ACCEPT_OVERAGE" -> {
                if (h.getVariance().signum() <= 0) throw new AfriException("There is no overage", ResponseEnum.VALIDATION_ERROR);
                h.setStatus(CashHandover.Status.CLOSED);
            }
            default -> throw new AfriException("Decide CHARGE_SHORTAGE, INVESTIGATE or ACCEPT_OVERAGE", ResponseEnum.VALIDATION_ERROR);
        }
        h.setReviewedBy(ctx.userId());
        h.setReviewComment(comment.trim());
        return handoverRepository.save(h);
    }

    @Transactional(readOnly = true)
    public List<CashHandover> handovers(AuthContext ctx) {
        return handoverRepository.findByTenantIdAndStatusInOrderByCreatedAt(tenant(ctx), EnumSet.of(CashHandover.Status.PENDING, CashHandover.Status.VARIANCE_REVIEW,
                CashHandover.Status.INVESTIGATION));
    }

    // ---------------------------------------------------------------- alerts

    @Transactional(readOnly = true)
    public List<FieldAlert> alerts(AuthContext ctx) {
        return alertRepository.findByTenantIdAndStatusOrderByCreatedAt(tenant(ctx), FieldAlert.Status.OPEN);
    }

    @Transactional
    public FieldAlert closeAlert(UUID id, String note, AuthContext ctx) {
        FieldAlert a = alertRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Alert not found", ResponseEnum.NOT_FOUND));
        AccessChangeRequest.requireDifferent(a.getOfficerId(), ctx.userId());
        if (note == null || note.isBlank()) throw new AfriException("Record what was found", ResponseEnum.VALIDATION_ERROR);
        a.setStatus(FieldAlert.Status.CLOSED);
        a.setClosedBy(ctx.userId());
        a.setClosedAt(LocalDateTime.now());
        a.setClosingNote(note.trim());
        return alertRepository.save(a);
    }

    void alert(UUID tenantId, UUID officerId, FieldAlert.Kind kind, String key, LocalDate date, String detail) {
        if (alertRepository.existsByTenantIdAndDedupeKey(tenantId, key)) return;
        FieldAlert a = new FieldAlert();
        a.setTenantId(tenantId);
        a.setOfficerId(officerId);
        a.setKind(kind);
        a.setDedupeKey(key);
        a.setAlertDate(date);
        a.setDetail(detail.length() > 1000 ? detail.substring(0, 1000) : detail);
        alertRepository.save(a);
        log.warn("FIELD_ALERT {} {}: {}", kind, officerId, detail);
    }

    // ---------------------------------------------------------------- helpers

    String baseCurrency(UUID tenantId) {
        return tenantService.getSettings(tenantId).getBaseCurrency();
    }

    /** The branch an officer's field cash belongs to: the branch of their customers, else the first one met. */
    UUID branchOf(UUID tenantId, UUID officerId) {
        return customerService.openByOfficer(tenantId, officerId).stream().map(CustomerProductView::branchId).filter(Objects::nonNull).findFirst()
                .orElseThrow(() -> new AfriException("The officer has no branch portfolio", ResponseEnum.VALIDATION_ERROR));
    }

    private CashHandover handover(UUID id, CashHandover.Status status, AuthContext ctx) {
        CashHandover h = handoverRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Handover not found", ResponseEnum.NOT_FOUND));
        if (status != null && h.getStatus() != status) throw new AfriException("The handover is " + h.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return h;
    }

    private static String name(Map<UUID, CustomerProductView> mine, UUID id) {
        CustomerProductView c = mine.get(id);
        return c == null ? String.valueOf(id) : c.displayName();
    }

    /** Metres between two points (haversine). */
    static double distance(BigDecimal lat1, BigDecimal lon1, BigDecimal lat2, BigDecimal lon2) {
        double r = 6371000, p1 = Math.toRadians(lat1.doubleValue()), p2 = Math.toRadians(lat2.doubleValue());
        double dp = p2 - p1, dl = Math.toRadians(lon2.doubleValue() - lon1.doubleValue());
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
