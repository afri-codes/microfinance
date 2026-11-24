package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.entities.FieldVerification;
import tz.com.microfinace.loans.entities.LoanApplication;
import tz.com.microfinace.loans.repositories.FieldVerificationRepository;
import tz.com.microfinace.loans.repositories.LoanApplicationRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Field verification (BP-17 step 8). For products that require it, a submitted application waits for the visit: the
 * field officer reports the date, GPS of home and business, photos and the signed visit form, whether the assets and
 * references were confirmed, findings and outcome. Until then it cannot be recommended or approved; the outcome is part
 * of what the analyst and approvers see. A failed visit can be repeated.
 */
@Service
@RequiredArgsConstructor
public class FieldVerificationService {
    public static final String PENDING = "PENDING";

    private final LoanApplicationRepository applicationRepository;
    private final FieldVerificationRepository verificationRepository;
    @PersistenceContext
    private EntityManager entityManager;

    public record VisitReport(LocalDate visitedOn, BigDecimal homeLatitude, BigDecimal homeLongitude, BigDecimal businessLatitude, BigDecimal businessLongitude,
                              List<UUID> fileIds, Boolean assetsConfirmed, Boolean referencesConfirmed, String findings, FieldVerification.Outcome outcome) {
    }

    @Transactional
    public FieldVerification report(UUID applicationId, VisitReport r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LoanApplication a = applicationRepository.findByIdAndTenantId(applicationId, tenantId).orElseThrow(() -> new AfriException("Loan application not found", ResponseEnum.NOT_FOUND));
        if (a.getStatus() != ApplicationStatus.SUBMITTED && a.getStatus() != ApplicationStatus.RECOMMENDED) {
            throw new AfriException("A visit is reported while the application is being assessed; it is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        if (a.getFieldVerification() == null) throw new AfriException("This product does not ask for a field verification", ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.visitedOn() == null || r.outcome() == null || r.findings() == null || r.findings().isBlank() || r.assetsConfirmed() == null || r.referencesConfirmed() == null) {
            throw new AfriException("Give the visit date, whether the assets and references were confirmed, the findings and the outcome", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.visitedOn().isAfter(LocalDate.now()) || (a.getSubmittedAt() != null && r.visitedOn().isBefore(a.getSubmittedAt().toLocalDate().minusDays(30)))) {
            throw new AfriException("The visit is reported once made, and not more than 30 days before submission", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.homeLatitude() == null || r.homeLongitude() == null) throw new AfriException("Give the home's GPS position", ResponseEnum.VALIDATION_ERROR);
        requireCoordinates(r.homeLatitude(), r.homeLongitude());
        if (r.businessLatitude() != null || r.businessLongitude() != null) requireCoordinates(r.businessLatitude(), r.businessLongitude());
        if (r.fileIds() == null || r.fileIds().isEmpty()) throw new AfriException("Attach the photos and the signed visit form", ResponseEnum.VALIDATION_ERROR);
        for (UUID f : r.fileIds()) {
            Long n = entityManager.createQuery("select count(u) from Upload u where u.id = :id and u.tenantId = :t", Long.class).setParameter("id", f).setParameter("t", tenantId).getSingleResult();
            if (n == 0) throw new AfriException("File " + f + " not found", ResponseEnum.NOT_FOUND);
        }
        if (r.outcome() == FieldVerification.Outcome.VERIFIED && !(r.assetsConfirmed() && r.referencesConfirmed())) {
            throw new AfriException("A visit is VERIFIED only when the assets and the references were confirmed", ResponseEnum.VALIDATION_ERROR);
        }
        FieldVerification v = new FieldVerification();
        v.setTenantId(tenantId);
        v.setApplicationId(a.getId());
        v.setVisitedOn(r.visitedOn());
        v.setVisitedBy(ctx.userId());
        v.setHome(r.homeLatitude(), r.homeLongitude());
        v.setBusiness(r.businessLatitude(), r.businessLongitude());
        v.setFileIds(String.join(",", r.fileIds().stream().map(UUID::toString).toList()));
        v.setAssetsConfirmed(r.assetsConfirmed());
        v.setReferencesConfirmed(r.referencesConfirmed());
        v.setFindings(r.findings().trim());
        v.setOutcome(r.outcome());
        v.setCreatedBy(ctx.userId());
        a.setFieldVerification(r.outcome().name());
        applicationRepository.save(a);
        return verificationRepository.save(v);
    }

    @Transactional(readOnly = true)
    public List<FieldVerification> visits(UUID applicationId, AuthContext ctx) {
        return verificationRepository.findByTenantIdAndApplicationIdOrderByCreatedAt(requireTenant(ctx), applicationId);
    }

    private static void requireCoordinates(BigDecimal lat, BigDecimal lng) {
        if (lat == null || lng == null || lat.abs().compareTo(BigDecimal.valueOf(90)) > 0 || lng.abs().compareTo(BigDecimal.valueOf(180)) > 0) {
            throw new AfriException("GPS positions are latitude -90..90 and longitude -180..180", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
