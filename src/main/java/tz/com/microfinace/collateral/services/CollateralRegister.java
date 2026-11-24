package tz.com.microfinace.collateral.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.collateral.entities.CollateralAsset;
import tz.com.microfinace.collateral.entities.CollateralPledge;
import tz.com.microfinace.collateral.entities.CollateralSettings;
import tz.com.microfinace.collateral.entities.CollateralValuation;
import tz.com.microfinace.collateral.repositories.CollateralAssetRepository;
import tz.com.microfinace.collateral.repositories.CollateralPledgeRepository;
import tz.com.microfinace.collateral.repositories.CollateralSettingsRepository;
import tz.com.microfinace.collateral.repositories.CollateralValuationRepository;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.loans.entities.CollateralType;
import tz.com.microfinace.loans.services.CollateralGate;
import tz.com.microfinace.loans.services.LoanEvent;
import tz.com.microfinace.savings.dto.HoldRequest;
import tz.com.microfinace.savings.entities.HoldType;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The collateral register (BP-19) and release (BP-26). An asset is registered once (by type and reference) for its
 * owner, valued by a valuer (recorded by one person, accepted by another), pledged to loan applications up to its
 * forced-sale value not already pledged, perfected when a second person confirms the charge is registered (savings: a
 * lien hold), active while the loan runs, and released by two people once the loan is repaid. Applications need the
 * policy's cover before approval and perfected liens before payout; customers with pledged assets cannot be closed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CollateralRegister implements CollateralGate {
    static final Set<CollateralPledge.Status> LIVE = EnumSet.of(CollateralPledge.Status.PROPOSED, CollateralPledge.Status.PERFECTED,
            CollateralPledge.Status.ACTIVE, CollateralPledge.Status.RELEASE_DUE, CollateralPledge.Status.RELEASE_REQUESTED);
    static final Set<String> DEAD_APPLICATION = Set.of("REJECTED", "CANCELLED", "EXPIRED");
    static final String HOLD_REFERENCE = "COLLATERAL";

    private final CollateralAssetRepository assetRepository;
    private final CollateralValuationRepository valuationRepository;
    private final CollateralPledgeRepository pledgeRepository;
    private final CollateralSettingsRepository settingsRepository;
    private final SavingsService savingsService;
    @PersistenceContext
    private EntityManager entityManager;

    public record AssetRequest(UUID ownerCustomerId, CollateralType type, String description, String reference, String location, String currency,
                               UUID savingsAccountId, String insurer, String insurancePolicyNo, LocalDate insuranceExpiresOn, List<UUID> fileIds) {
    }

    public record ValuationRequest(String valuer, LocalDate valuedOn, BigDecimal marketValue, BigDecimal forcedSaleValue, UUID reportFileId) {
    }

    public record PledgeRequest(UUID assetId, UUID applicationId, BigDecimal amount, UUID ownerConsentFileId) {
    }

    public record Perfection(String lienRegistry, String lienReference, UUID lienFileId) {
    }

    public record AssetView(CollateralAsset asset, List<CollateralValuation> valuations, List<CollateralPledge> pledges, BigDecimal available) {
    }

    public record Due(String kind, CollateralAsset asset, LocalDate dueOn) {
    }

    // ---------------------------------------------------------------- register

    @Transactional
    public CollateralAsset register(AssetRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.ownerCustomerId() == null || r.type() == null || blank(r.description()) || blank(r.reference()) || blank(r.currency())) {
            throw new AfriException("Give the owner, type, description, reference (title deed, registration or serial number) and currency", ResponseEnum.VALIDATION_ERROR);
        }
        Long owner = entityManager.createQuery("select count(c) from Customer c where c.id = :id and c.tenantId = :t", Long.class)
                .setParameter("id", r.ownerCustomerId()).setParameter("t", tenantId).getSingleResult();
        if (owner == 0) throw new AfriException("Customer not found", ResponseEnum.NOT_FOUND);
        if (r.type() == CollateralType.SAVINGS) {
            if (r.savingsAccountId() == null) throw new AfriException("Savings collateral needs the account the lien is held on", ResponseEnum.VALIDATION_ERROR);
            Object[] s = entityManager.createQuery("select s.customerId, s.currency from SavingsAccount s where s.id = :id and s.tenantId = :t", Object[].class)
                    .setParameter("id", r.savingsAccountId()).setParameter("t", tenantId).getResultList().stream().findFirst()
                    .orElseThrow(() -> new AfriException("Savings account not found", ResponseEnum.NOT_FOUND));
            if (!r.ownerCustomerId().equals(s[0])) throw new AfriException("The savings account belongs to another customer", ResponseEnum.VALIDATION_ERROR);
            if (!r.currency().trim().equalsIgnoreCase((String) s[1])) throw new AfriException("The savings account is in " + s[1], ResponseEnum.VALIDATION_ERROR);
        } else if (r.savingsAccountId() != null) {
            throw new AfriException("Only savings collateral names an account", ResponseEnum.VALIDATION_ERROR);
        }
        assetRepository.findFirstByTenantIdAndTypeAndReferenceIgnoreCaseAndStatusNot(tenantId, r.type(), r.reference().trim(), CollateralAsset.Status.WITHDRAWN)
                .ifPresent(x -> {
                    throw new AfriException(r.type() + " " + r.reference().trim() + " is already registered as " + x.getAssetNo(), ResponseEnum.VALIDATION_ERROR);
                });
        List<UUID> files = r.fileIds() == null ? List.of() : r.fileIds();
        for (UUID f : files) requireFile(tenantId, f);
        CollateralAsset a = new CollateralAsset();
        a.setTenantId(tenantId);
        a.setAssetNo(DocumentNumbers.next("COL", no -> assetRepository.existsByTenantIdAndAssetNo(tenantId, no)));
        a.setOwnerCustomerId(r.ownerCustomerId());
        a.setType(r.type());
        a.setDescription(r.description().trim());
        a.setReference(r.reference().trim());
        a.setLocation(blank(r.location()) ? null : r.location().trim());
        a.setCurrency(r.currency().trim().toUpperCase());
        a.setSavingsAccountId(r.savingsAccountId());
        a.setInsurer(blank(r.insurer()) ? null : r.insurer().trim());
        a.setInsurancePolicyNo(blank(r.insurancePolicyNo()) ? null : r.insurancePolicyNo().trim());
        a.setInsuranceExpiresOn(r.insuranceExpiresOn());
        a.setFileIds(files.isEmpty() ? null : String.join(",", files.stream().map(UUID::toString).toList()));
        a.setCreatedBy(ctx.userId());
        return assetRepository.save(a);
    }

    /** Insurance renewed, location moved or documents added; type, reference and owner never change. */
    @Transactional
    public CollateralAsset update(UUID id, AssetRequest r, AuthContext ctx) {
        CollateralAsset a = find(id, ctx);
        if (a.getStatus() == CollateralAsset.Status.WITHDRAWN || a.getStatus() == CollateralAsset.Status.DISPOSED) throw new AfriException("The asset is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null) throw new AfriException("Give what changed", ResponseEnum.VALIDATION_ERROR);
        if (!blank(r.description())) a.setDescription(r.description().trim());
        if (!blank(r.location())) a.setLocation(r.location().trim());
        if (!blank(r.insurer())) a.setInsurer(r.insurer().trim());
        if (!blank(r.insurancePolicyNo())) a.setInsurancePolicyNo(r.insurancePolicyNo().trim());
        if (r.insuranceExpiresOn() != null) a.setInsuranceExpiresOn(r.insuranceExpiresOn());
        if (r.fileIds() != null && !r.fileIds().isEmpty()) {
            for (UUID f : r.fileIds()) requireFile(a.getTenantId(), f);
            Set<String> all = new LinkedHashSet<>(a.getFileIds() == null ? List.of() : List.of(a.getFileIds().split(",")));
            r.fileIds().forEach(f -> all.add(f.toString()));
            a.setFileIds(String.join(",", all));
        }
        return assetRepository.save(a);
    }

    /** Taken off the register when nothing is pledged on it (returned to the owner, never used). */
    @Transactional
    public CollateralAsset withdraw(UUID id, String reason, AuthContext ctx) {
        CollateralAsset a = find(id, ctx);
        if (blank(reason)) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        if (a.getStatus() != CollateralAsset.Status.REGISTERED || !live(a).isEmpty()) {
            throw new AfriException("Only an asset with no lien can be withdrawn; it is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        a.setStatus(CollateralAsset.Status.WITHDRAWN);
        log.info("COLLATERAL {} withdrawn by {}: {}", a.getAssetNo(), ctx.userId(), reason.trim());
        return assetRepository.save(a);
    }

    // ---------------------------------------------------------------- valuation

    @Transactional
    public CollateralValuation recordValuation(UUID assetId, ValuationRequest r, AuthContext ctx) {
        CollateralAsset a = find(assetId, ctx);
        if (a.getStatus() == CollateralAsset.Status.WITHDRAWN || a.getStatus() == CollateralAsset.Status.DISPOSED) throw new AfriException("The asset is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.valuer()) || r.valuedOn() == null || r.marketValue() == null || r.forcedSaleValue() == null) {
            throw new AfriException("Give the valuer, the date, the market value and the forced-sale value", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.valuedOn().isAfter(LocalDate.now())) throw new AfriException("A valuation is recorded once it was made", ResponseEnum.VALIDATION_ERROR);
        if (r.marketValue().signum() <= 0 || r.forcedSaleValue().signum() <= 0 || r.forcedSaleValue().compareTo(r.marketValue()) > 0) {
            throw new AfriException("Values are positive and the forced-sale value is not above the market value", ResponseEnum.VALIDATION_ERROR);
        }
        if (a.getType() != CollateralType.SAVINGS && r.reportFileId() == null) throw new AfriException("Attach the valuer's report", ResponseEnum.VALIDATION_ERROR);
        if (r.reportFileId() != null) requireFile(a.getTenantId(), r.reportFileId());
        if (valuationRepository.existsByAssetIdAndStatus(a.getId(), CollateralValuation.Status.PENDING)) {
            throw new AfriException("A valuation of this asset is already waiting for a decision", ResponseEnum.VALIDATION_ERROR);
        }
        CollateralValuation v = new CollateralValuation();
        v.setAssetId(a.getId());
        v.setValuer(r.valuer().trim());
        v.setValuedOn(r.valuedOn());
        v.setMarketValue(r.marketValue());
        v.setForcedSaleValue(r.forcedSaleValue());
        v.setReportFileId(r.reportFileId());
        v.setRecordedBy(ctx.userId());
        v.setCreatedBy(ctx.userId());
        return valuationRepository.save(v);
    }

    /** Accepted by someone other than who recorded it; the asset then carries its values. */
    @Transactional
    public CollateralValuation decideValuation(UUID valuationId, boolean approve, String comment, AuthContext ctx) {
        CollateralValuation v = valuationRepository.findById(valuationId).orElseThrow(() -> new AfriException("Valuation not found", ResponseEnum.NOT_FOUND));
        CollateralAsset a = find(v.getAssetId(), ctx);
        if (v.getStatus() != CollateralValuation.Status.PENDING) throw new AfriException("The valuation is " + v.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(v.getRecordedBy(), ctx.userId());
        if (!approve && blank(comment)) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        v.setStatus(approve ? CollateralValuation.Status.APPROVED : CollateralValuation.Status.REJECTED);
        v.setDecidedBy(ctx.userId());
        v.setComment(blank(comment) ? null : comment.trim());
        if (approve && (a.getValuedOn() == null || !v.getValuedOn().isBefore(a.getValuedOn()))) {
            a.setMarketValue(v.getMarketValue());
            a.setForcedSaleValue(v.getForcedSaleValue());
            a.setValuedOn(v.getValuedOn());
            assetRepository.save(a);
            BigDecimal pledged = live(a).stream().map(CollateralPledge::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (pledged.compareTo(a.getForcedSaleValue()) > 0) { // the security fell below what it backs: credit risk must know
                log.warn("COLLATERAL {} revalued to {} but {} is pledged on it", a.getAssetNo(), a.getForcedSaleValue(), pledged);
            }
        }
        return valuationRepository.save(v);
    }

    // ---------------------------------------------------------------- liens

    @Transactional
    public CollateralPledge pledge(PledgeRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.assetId() == null || r.applicationId() == null) throw new AfriException("Give the asset and the loan application", ResponseEnum.VALIDATION_ERROR);
        CollateralAsset a = find(r.assetId(), ctx);
        Object[] app = entityManager.createQuery("select x.applicationNo, x.customerId, x.currency, x.status from LoanApplication x where x.id = :id and x.tenantId = :t", Object[].class)
                .setParameter("id", r.applicationId()).setParameter("t", tenantId).getResultList().stream().findFirst()
                .orElseThrow(() -> new AfriException("Loan application not found", ResponseEnum.NOT_FOUND));
        String appStatus = String.valueOf(app[3]);
        if (!Set.of("DRAFT", "SUBMITTED", "RECOMMENDED", "APPROVED", "ACCEPTED").contains(appStatus)) {
            throw new AfriException("Collateral is pledged before the payout; the application is " + appStatus, ResponseEnum.VALIDATION_ERROR);
        }
        if (a.getStatus() != CollateralAsset.Status.REGISTERED && a.getStatus() != CollateralAsset.Status.PLEDGED) throw new AfriException("The asset is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (!a.getCurrency().equals(app[2])) throw new AfriException("The asset is valued in " + a.getCurrency() + " and the loan is in " + app[2], ResponseEnum.VALIDATION_ERROR);
        CollateralSettings s = settings(tenantId);
        if (a.getValuedOn() == null || a.getValuedOn().isBefore(LocalDate.now().minusMonths(s.getMaxValuationAgeMonths()))) {
            throw new AfriException("The asset needs an accepted valuation from the last " + s.getMaxValuationAgeMonths() + " months", ResponseEnum.VALIDATION_ERROR);
        }
        if (pledgeRepository.findByTenantIdAndApplicationId(tenantId, r.applicationId()).stream().anyMatch(p -> p.getAssetId().equals(a.getId()) && LIVE.contains(p.getStatus()))) {
            throw new AfriException(a.getAssetNo() + " is already pledged to this application", ResponseEnum.VALIDATION_ERROR);
        }
        boolean thirdParty = !a.getOwnerCustomerId().equals(app[1]);
        if (thirdParty && r.ownerConsentFileId() == null) throw new AfriException("The asset belongs to someone else: attach the owner's signed consent", ResponseEnum.VALIDATION_ERROR);
        if (r.ownerConsentFileId() != null) requireFile(tenantId, r.ownerConsentFileId());
        BigDecimal available = available(a);
        BigDecimal amount = r.amount() == null ? available : r.amount();
        if (amount.signum() <= 0) throw new AfriException(a.getAssetNo() + " has no value left to pledge", ResponseEnum.VALIDATION_ERROR);
        if (amount.compareTo(available) > 0) {
            throw new AfriException(a.getAssetNo() + " can secure at most " + available.toPlainString() + " more (forced-sale value less other liens)", ResponseEnum.VALIDATION_ERROR);
        }
        CollateralPledge p = new CollateralPledge();
        p.setTenantId(tenantId);
        p.setAssetId(a.getId());
        p.setApplicationId(r.applicationId());
        p.setApplicationNo((String) app[0]);
        p.setAmount(amount);
        p.setCurrency(a.getCurrency());
        p.setOwnerConsentFileId(r.ownerConsentFileId());
        p.setProposedBy(ctx.userId());
        p.setCreatedBy(ctx.userId());
        a.setStatus(CollateralAsset.Status.PLEDGED);
        assetRepository.save(a);
        return pledgeRepository.save(p);
    }

    /**
     * A second person confirms the charge is registered (registry and reference, with the registered charge as a file);
     * savings collateral gets a lien hold on the account instead.
     */
    @Transactional
    public CollateralPledge perfect(UUID pledgeId, Perfection r, AuthContext ctx) {
        CollateralPledge p = findPledge(pledgeId, ctx);
        if (p.getStatus() != CollateralPledge.Status.PROPOSED) throw new AfriException("The lien is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(p.getProposedBy(), ctx.userId());
        CollateralAsset a = find(p.getAssetId(), ctx);
        if (a.getType() == CollateralType.SAVINGS) {
            savingsService.placeHold(a.getSavingsAccountId(), new HoldRequest(HoldType.LIEN, p.getAmount(), "Collateral " + a.getAssetNo() + " for " + p.getApplicationNo(),
                    HOLD_REFERENCE, p.getId().toString(), null), ctx);
            p.setSavingsHoldId(entityManager.createQuery("select h.id from SavingsHold h where h.accountId = :a and h.referenceId = :r order by h.createdAt desc", UUID.class)
                    .setParameter("a", a.getSavingsAccountId()).setParameter("r", p.getId().toString()).setMaxResults(1).getSingleResult());
            p.setLienRegistry("Savings lien");
            p.setLienReference(p.getSavingsHoldId().toString());
        } else {
            if (r == null || blank(r.lienRegistry()) || blank(r.lienReference()) || r.lienFileId() == null) {
                throw new AfriException("Give where the charge is registered, its reference and the registered charge as a file", ResponseEnum.VALIDATION_ERROR);
            }
            requireFile(p.getTenantId(), r.lienFileId());
            p.setLienRegistry(r.lienRegistry().trim());
            p.setLienReference(r.lienReference().trim());
            p.setLienFileId(r.lienFileId());
        }
        p.setStatus(CollateralPledge.Status.PERFECTED);
        p.setPerfectedBy(ctx.userId());
        p.setPerfectedAt(LocalDateTime.now());
        return pledgeRepository.save(p);
    }

    /** Before the payout: taken off the application (a perfected savings lien is released). */
    @Transactional
    public CollateralPledge cancel(UUID pledgeId, String reason, AuthContext ctx) {
        CollateralPledge p = findPledge(pledgeId, ctx);
        if (p.getStatus() != CollateralPledge.Status.PROPOSED && p.getStatus() != CollateralPledge.Status.PERFECTED) {
            throw new AfriException("A lien for a paid-out loan is released, not cancelled; it is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        if (blank(reason)) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        end(p, CollateralPledge.Status.CANCELLED, reason.trim());
        return p;
    }

    /** The loan is repaid: someone asks for the release, with the discharge letter for the owner. */
    @Transactional
    public CollateralPledge requestRelease(UUID pledgeId, UUID releaseFileId, AuthContext ctx) {
        CollateralPledge p = findPledge(pledgeId, ctx);
        if (p.getStatus() != CollateralPledge.Status.RELEASE_DUE) {
            throw new AfriException(p.getStatus() == CollateralPledge.Status.ACTIVE ? "The loan is still running" : "The lien is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        CollateralAsset a = find(p.getAssetId(), ctx);
        if (a.getType() != CollateralType.SAVINGS && releaseFileId == null) throw new AfriException("Attach the discharge letter for the registry and the owner", ResponseEnum.VALIDATION_ERROR);
        if (releaseFileId != null) requireFile(p.getTenantId(), releaseFileId);
        p.setReleaseFileId(releaseFileId);
        p.setReleaseRequestedBy(ctx.userId());
        p.setStatus(CollateralPledge.Status.RELEASE_REQUESTED);
        return pledgeRepository.save(p);
    }

    /** Approved by someone other than who asked: the lien ends, documents go back to the owner. */
    @Transactional
    public CollateralPledge approveRelease(UUID pledgeId, AuthContext ctx) {
        CollateralPledge p = findPledge(pledgeId, ctx);
        if (p.getStatus() != CollateralPledge.Status.RELEASE_REQUESTED) throw new AfriException("The lien is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(p.getReleaseRequestedBy(), ctx.userId());
        p.setReleasedBy(ctx.userId());
        end(p, CollateralPledge.Status.RELEASED, "Loan " + p.getLoanNo() + " repaid");
        log.info("COLLATERAL lien {} on {} released by {}", p.getId(), p.getLoanNo(), ctx.userId());
        return p;
    }

    /** Recovery takes the asset (BP-29): the lien is enforced and the asset marked repossessed. */
    @Transactional
    public CollateralPledge enforce(UUID pledgeId, UUID legalCaseId, AuthContext ctx) {
        CollateralPledge p = findPledge(pledgeId, ctx);
        if (p.getStatus() != CollateralPledge.Status.ACTIVE) throw new AfriException("Only the lien of a running or written-off loan is enforced; it is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        Long found = entityManager.createQuery("select count(c) from LegalCase c where c.id = :id and c.tenantId = :t and c.loanId = :l", Long.class)
                .setParameter("id", legalCaseId).setParameter("t", p.getTenantId()).setParameter("l", p.getLoanId()).getSingleResult();
        if (legalCaseId == null || found == 0) throw new AfriException("Enforce through the loan's legal case", ResponseEnum.VALIDATION_ERROR);
        CollateralAsset a = find(p.getAssetId(), ctx);
        p.setStatus(CollateralPledge.Status.ENFORCED);
        p.setEndReason("Enforced by legal case " + legalCaseId);
        a.setStatus(CollateralAsset.Status.REPOSSESSED);
        a.setLegalCaseId(legalCaseId);
        assetRepository.save(a);
        return pledgeRepository.save(p);
    }

    // ---------------------------------------------------------------- loan events

    @EventListener
    @Transactional
    public void on(LoanEvent e) {
        switch (e.type()) {
            case LOAN_DISBURSED -> {
                Object[] l = entityManager.createQuery("select l.applicationId, l.loanNo from Loan l where l.id = :id", Object[].class).setParameter("id", e.id()).getSingleResult();
                for (CollateralPledge p : pledgeRepository.findByTenantIdAndApplicationId(e.tenantId(), (UUID) l[0])) {
                    if (p.getStatus() != CollateralPledge.Status.PERFECTED) continue;
                    p.setLoanId(e.id());
                    p.setLoanNo((String) l[1]);
                    p.setStatus(CollateralPledge.Status.ACTIVE);
                    pledgeRepository.save(p);
                }
            }
            case LOAN_FULLY_PAID, LOAN_CLOSED, LOAN_CANCELLED_COOLING_OFF -> {
                for (CollateralPledge p : pledgeRepository.findByLoanId(e.id())) {
                    if (p.getStatus() != CollateralPledge.Status.ACTIVE) continue;
                    p.setStatus(CollateralPledge.Status.RELEASE_DUE);
                    pledgeRepository.save(p);
                }
            }
            case LOAN_REJECTED -> {
                for (CollateralPledge p : pledgeRepository.findByTenantIdAndApplicationId(e.tenantId(), e.id())) {
                    if (p.getStatus() == CollateralPledge.Status.PROPOSED || p.getStatus() == CollateralPledge.Status.PERFECTED) end(p, CollateralPledge.Status.CANCELLED, "Application rejected");
                }
            }
            default -> { }
        }
    }

    // ---------------------------------------------------------------- the gate

    @Override
    @Transactional(readOnly = true)
    public Cover cover(UUID tenantId, UUID applicationId, BigDecimal amount) {
        List<CollateralPledge> pledges = pledgeRepository.findByTenantIdAndApplicationId(tenantId, applicationId).stream()
                .filter(p -> p.getStatus() == CollateralPledge.Status.PROPOSED || p.getStatus() == CollateralPledge.Status.PERFECTED).toList();
        if (pledges.isEmpty()) return new Cover(0, BigDecimal.ZERO, List.of());
        BigDecimal value = pledges.stream().map(CollateralPledge::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<String> problems = new ArrayList<>();
        BigDecimal percent = settings(tenantId).getMinCoverPercent();
        BigDecimal needed = amount.multiply(percent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        if (value.compareTo(needed) < 0) {
            problems.add("pledged collateral " + value.toPlainString() + " is below the " + percent.stripTrailingZeros().toPlainString() + "% cover needed (" + needed.toPlainString() + ")");
        }
        return new Cover(pledges.size(), value, problems);
    }

    @Override
    @Transactional(readOnly = true)
    public void requirePerfected(UUID tenantId, UUID applicationId) {
        List<String> open = pledgeRepository.findByTenantIdAndApplicationId(tenantId, applicationId).stream()
                .filter(p -> p.getStatus() == CollateralPledge.Status.PROPOSED).map(p -> assetRepository.findById(p.getAssetId()).map(CollateralAsset::getAssetNo).orElse("?")).toList();
        if (!open.isEmpty()) throw new AfriException("Register the charge before the payout: lien on " + String.join(", ", open) + " is not perfected", ResponseEnum.VALIDATION_ERROR);
    }

    // ---------------------------------------------------------------- views

    @Transactional(readOnly = true)
    public List<CollateralAsset> assets(UUID ownerCustomerId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return ownerCustomerId == null ? assetRepository.findTop500ByTenantIdOrderByCreatedAtDesc(tenantId)
                : assetRepository.findByTenantIdAndOwnerCustomerIdOrderByCreatedAt(tenantId, ownerCustomerId);
    }

    @Transactional(readOnly = true)
    public AssetView get(UUID id, AuthContext ctx) {
        CollateralAsset a = find(id, ctx);
        return new AssetView(a, valuationRepository.findByAssetIdOrderByValuedOnDescCreatedAtDesc(a.getId()), pledgeRepository.findByAssetIdOrderByCreatedAt(a.getId()), available(a));
    }

    @Transactional(readOnly = true)
    public List<CollateralPledge> pledgesOfApplication(UUID applicationId, AuthContext ctx) {
        return pledgeRepository.findByTenantIdAndApplicationId(requireTenant(ctx), applicationId);
    }

    /** The work list: liens to release, revaluations due on pledged assets, insurance expiring. */
    @Transactional(readOnly = true)
    public Map<String, Object> due(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        CollateralSettings s = settings(tenantId);
        LocalDate today = LocalDate.now();
        List<Due> assets = new ArrayList<>();
        for (CollateralAsset a : assetRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.of(CollateralAsset.Status.PLEDGED))) {
            if (a.getType() != CollateralType.SAVINGS && (a.getValuedOn() == null || !a.getValuedOn().plusMonths(s.getRevaluationMonths()).isAfter(today))) {
                assets.add(new Due("REVALUATION", a, a.getValuedOn() == null ? today : a.getValuedOn().plusMonths(s.getRevaluationMonths())));
            }
            if (a.getInsuranceExpiresOn() != null && !a.getInsuranceExpiresOn().isAfter(today.plusDays(s.getInsuranceNoticeDays()))) {
                assets.add(new Due("INSURANCE", a, a.getInsuranceExpiresOn()));
            }
        }
        assets.sort(Comparator.comparing(Due::dueOn));
        return Map.of("releases", pledgeRepository.findTop500ByTenantIdAndStatusInOrderByCreatedAt(tenantId,
                EnumSet.of(CollateralPledge.Status.RELEASE_DUE, CollateralPledge.Status.RELEASE_REQUESTED)), "assets", assets);
    }

    @Transactional(readOnly = true)
    public CollateralSettings getSettings(AuthContext ctx) {
        return settings(requireTenant(ctx));
    }

    @Transactional
    public CollateralSettings saveSettings(CollateralSettings r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.getMinCoverPercent() == null || r.getMinCoverPercent().signum() < 0 || r.getMaxValuationAgeMonths() == null || r.getMaxValuationAgeMonths() < 1
                || r.getRevaluationMonths() == null || r.getRevaluationMonths() < 1 || r.getInsuranceNoticeDays() == null || r.getInsuranceNoticeDays() < 0) {
            throw new AfriException("Give the cover percentage, the valuation age and revaluation months (at least 1) and the insurance notice days", ResponseEnum.VALIDATION_ERROR);
        }
        CollateralSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            CollateralSettings x = new CollateralSettings();
            x.setTenantId(tenantId);
            return x;
        });
        s.setMinCoverPercent(r.getMinCoverPercent());
        s.setMaxValuationAgeMonths(r.getMaxValuationAgeMonths());
        s.setRevaluationMonths(r.getRevaluationMonths());
        s.setInsuranceNoticeDays(r.getInsuranceNoticeDays());
        s.setUpdatedBy(ctx.userId());
        return settingsRepository.save(s);
    }

    // ---------------------------------------------------------------- helpers

    /** Forced-sale value less what live liens already hold (liens of rejected, cancelled or expired applications are ended first). */
    BigDecimal available(CollateralAsset a) {
        if (a.getForcedSaleValue() == null) return BigDecimal.ZERO;
        BigDecimal held = live(a).stream().map(CollateralPledge::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return a.getForcedSaleValue().subtract(held).max(BigDecimal.ZERO);
    }

    private List<CollateralPledge> live(CollateralAsset a) {
        List<CollateralPledge> out = new ArrayList<>();
        for (CollateralPledge p : pledgeRepository.findByAssetIdAndStatusIn(a.getId(), LIVE)) {
            if ((p.getStatus() == CollateralPledge.Status.PROPOSED || p.getStatus() == CollateralPledge.Status.PERFECTED) && deadApplication(p)) continue;
            out.add(p);
        }
        return out;
    }

    private boolean deadApplication(CollateralPledge p) {
        Object s = entityManager.createQuery("select x.status from LoanApplication x where x.id = :id", Object.class).setParameter("id", p.getApplicationId())
                .getResultList().stream().findFirst().orElse(null);
        return s != null && DEAD_APPLICATION.contains(String.valueOf(s));
    }

    /** Ends a lien; the savings lien hold goes with it; the asset is free again when nothing else is pledged on it. */
    private void end(CollateralPledge p, CollateralPledge.Status status, String reason) {
        if (p.getSavingsHoldId() != null) {
            Object holdStatus = entityManager.createQuery("select h.status from SavingsHold h where h.id = :id", Object.class).setParameter("id", p.getSavingsHoldId()).getSingleResult();
            if ("ACTIVE".equals(String.valueOf(holdStatus))) { // the lien ends with the pledge decided by two people, so the system lifts the hold
                CollateralAsset a = assetRepository.findById(p.getAssetId()).orElseThrow();
                savingsService.releaseHold(a.getSavingsAccountId(), p.getSavingsHoldId(), reason, new AuthContext(null, p.getTenantId(), null, "SYSTEM"));
            }
        }
        p.setStatus(status);
        p.setEndReason(reason);
        p.setReleasedAt(LocalDateTime.now());
        pledgeRepository.save(p);
        CollateralAsset a = assetRepository.findById(p.getAssetId()).orElseThrow();
        if (a.getStatus() == CollateralAsset.Status.PLEDGED && live(a).stream().noneMatch(x -> !x.getId().equals(p.getId()))) {
            a.setStatus(CollateralAsset.Status.REGISTERED);
            assetRepository.save(a);
        }
    }

    CollateralSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            CollateralSettings s = new CollateralSettings();
            s.setTenantId(tenantId);
            return s;
        });
    }

    private CollateralAsset find(UUID id, AuthContext ctx) {
        return assetRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Collateral asset not found", ResponseEnum.NOT_FOUND));
    }

    private CollateralPledge findPledge(UUID id, AuthContext ctx) {
        return pledgeRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Lien not found", ResponseEnum.NOT_FOUND));
    }

    private void requireFile(UUID tenantId, UUID fileId) {
        Long n = entityManager.createQuery("select count(u) from Upload u where u.id = :id and u.tenantId = :t", Long.class)
                .setParameter("id", fileId).setParameter("t", tenantId).getSingleResult();
        if (n == 0) throw new AfriException("File " + fileId + " not found", ResponseEnum.NOT_FOUND);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
