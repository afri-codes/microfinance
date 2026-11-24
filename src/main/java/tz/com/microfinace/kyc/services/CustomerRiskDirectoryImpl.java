package tz.com.microfinace.kyc.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.kyc.entities.*;
import tz.com.microfinace.kyc.repositories.KycProfileRepository;
import tz.com.microfinace.kyc.repositories.ScreeningResultRepository;
import tz.com.microfinace.kyc.repositories.WatchlistEntryRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerRiskDirectoryImpl implements CustomerRiskDirectory {
    private final KycProfileRepository profileRepository;
    private final ScreeningResultRepository resultRepository;
    private final WatchlistEntryRepository watchlistRepository;

    @Value("${kyc.screening.name-threshold:0.88}")
    private double nameThreshold;

    @Override
    @Transactional(readOnly = true)
    public CustomerRisk risk(UUID tenantId, UUID customerId) {
        KycProfile p = profileRepository.findByTenantIdAndCustomerId(tenantId, customerId).orElse(null);
        List<ScreeningResult> hits = resultRepository.findByCustomerId(customerId);
        boolean potential = hits.stream().anyMatch(h -> h.getStatus() == ScreeningStatus.POTENTIAL);
        boolean sanctioned = hits.stream().anyMatch(h -> h.getStatus() == ScreeningStatus.TRUE_MATCH && h.getCategory() != ListCategory.PEP);
        return new CustomerRisk(p == null ? null : p.getRiskLevel(), p != null && p.isPep(), potential, sanctioned);
    }

    @Override
    @Transactional(readOnly = true)
    public List<NameHit> screenName(UUID tenantId, String name) {
        List<NameHit> out = new ArrayList<>();
        if (name == null || name.isBlank()) return out;
        for (WatchlistEntry e : watchlistRepository.findApplicable(tenantId)) {
            double similarity = NameMatcher.similarity(name, e.getFullName());
            if (similarity >= nameThreshold) {
                out.add(new NameHit(e.getListName(), e.getCategory(), e.getFullName(), BigDecimal.valueOf(similarity).setScale(4, RoundingMode.HALF_UP)));
            }
        }
        out.sort(Comparator.comparing(NameHit::score).reversed());
        return out;
    }

    @Override
    @Transactional
    public void raiseRisk(UUID tenantId, UUID customerId, String reason) {
        profileRepository.findByTenantIdAndCustomerId(tenantId, customerId).ifPresent(p -> {
            if (p.getRiskLevel() == RiskLevel.HIGH) return;
            p.setRiskLevel(RiskLevel.HIGH);
            profileRepository.save(p);
            log.warn("Customer {} raised to HIGH risk: {}", customerId, reason);
        });
    }
}
