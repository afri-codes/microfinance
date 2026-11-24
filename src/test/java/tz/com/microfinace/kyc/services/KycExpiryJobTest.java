package tz.com.microfinace.kyc.services;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.entities.KycProfile;
import tz.com.microfinace.kyc.entities.KycStatus;
import tz.com.microfinace.kyc.repositories.KycProfileRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class KycExpiryJobTest {
    @Mock KycProfileRepository profileRepository;
    @Mock CustomerService customerService;
    @InjectMocks KycExpiryJob job;

    @Test
    void marksReviewsDueAndExpiresLapsedKycAndTellsTheCustomerPackage() {
        ReflectionTestUtils.setField(job, "noticeDays", 30);
        LocalDate today = LocalDate.now();
        KycProfile dueSoon = profile(KycStatus.APPROVED, today.plusDays(20));
        KycProfile lapsed = profile(KycStatus.REVIEW_DUE, today.minusDays(1));
        KycProfile expiredDocument = profile(KycStatus.APPROVED, today.plusYears(1));
        when(profileRepository.findWithExpiredDocuments(any(), eq(today))).thenReturn(List.of(expiredDocument));
        when(profileRepository.findByStatusAndNextReviewDateLessThanEqual(KycStatus.REVIEW_DUE, today.minusDays(1))).thenReturn(List.of(lapsed));
        when(profileRepository.findByStatusAndNextReviewDateLessThanEqual(KycStatus.APPROVED, today.plusDays(30))).thenReturn(List.of(dueSoon));

        job.run();

        assertThat(dueSoon.getStatus()).isEqualTo(KycStatus.REVIEW_DUE);
        assertThat(lapsed.getStatus()).isEqualTo(KycStatus.EXPIRED);
        assertThat(expiredDocument.getStatus()).isEqualTo(KycStatus.EXPIRED);
        verify(customerService).updateKycStatus(dueSoon.getTenantId(), dueSoon.getCustomerId(), "REVIEW_DUE");
        verify(customerService).updateKycStatus(lapsed.getTenantId(), lapsed.getCustomerId(), "EXPIRED");
    }

    private static KycProfile profile(KycStatus status, LocalDate nextReview) {
        KycProfile p = new KycProfile();
        p.setTenantId(UUID.randomUUID());
        p.setCustomerId(UUID.randomUUID());
        p.setStatus(status);
        p.setNextReviewDate(nextReview);
        return p;
    }
}
