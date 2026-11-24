package tz.com.microfinace.kyc.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.entities.KycProfile;
import tz.com.microfinace.kyc.entities.KycStatus;
import tz.com.microfinace.kyc.repositories.KycProfileRepository;

import java.time.LocalDate;
import java.util.List;

/**
 * Daily KYC upkeep (BP-09), all institutions: approved KYC within {@code kyc.review.notice-days} of its review date
 * becomes REVIEW_DUE; KYC past its review date or holding an expired document becomes EXPIRED. The customer's kycStatus
 * follows, which loans and savings use to block new loans (deposits and repayments stay allowed, FR-CUS-10).
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class KycExpiryJob {
    private final KycProfileRepository profileRepository;
    private final CustomerService customerService;

    @Value("${kyc.review.notice-days:30}")
    private int noticeDays;

    @Scheduled(cron = "${kyc.review.cron:0 30 1 * * *}")
    @SchedulerLock(name = "kycExpiry", lockAtMostFor = "PT30M")
    @Transactional
    public void run() {
        LocalDate today = LocalDate.now();
        int expired = 0;
        for (KycProfile p : profileRepository.findWithExpiredDocuments(List.of(KycStatus.APPROVED, KycStatus.REVIEW_DUE), today)) {
            expired += mark(p, KycStatus.EXPIRED, "A document has expired");
        }
        for (KycProfile p : profileRepository.findByStatusAndNextReviewDateLessThanEqual(KycStatus.REVIEW_DUE, today.minusDays(1))) {
            expired += mark(p, KycStatus.EXPIRED, "Periodic review not completed by " + p.getNextReviewDate());
        }
        int due = 0;
        for (KycProfile p : profileRepository.findByStatusAndNextReviewDateLessThanEqual(KycStatus.APPROVED, today.plusDays(noticeDays))) {
            due += mark(p, KycStatus.REVIEW_DUE, "Periodic review due by " + p.getNextReviewDate());
        }
        log.info("KYC upkeep: {} review(s) due, {} expired", due, expired);
    }

    private int mark(KycProfile profile, KycStatus status, String reason) {
        if (profile.getStatus() == status) {
            return 0;
        }
        profile.setStatus(status);
        profile.setDecisionReason(reason);
        profileRepository.save(profile);
        customerService.updateKycStatus(profile.getTenantId(), profile.getCustomerId(), status.name());
        return 1;
    }
}
