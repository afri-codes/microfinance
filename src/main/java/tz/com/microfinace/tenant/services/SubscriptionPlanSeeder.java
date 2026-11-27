package tz.com.microfinace.tenant.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.tenant.entities.SubscriptionPlan;
import tz.com.microfinace.tenant.entities.TenancyModel;
import tz.com.microfinace.tenant.repositories.SubscriptionPlanRepository;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Creates the standard plans on first start-up (only those missing; existing plans are never overwritten). All share
 * one schema with row-level security (see {@link TenancyModel}); migration V2 moved existing plans to it.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class SubscriptionPlanSeeder implements ApplicationRunner {
    private final SubscriptionPlanRepository planRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seed("STARTER", "Starter", TenancyModel.SHARED_SCHEMA, 5_000, 10_000, 5, 25, 20_000, 5_120, 50_000,
                "300000", Set.of("SAVINGS", "LOANS", "MOBILE_MONEY"));
        seed("GROWTH", "Growth", TenancyModel.SHARED_SCHEMA, 50_000, 100_000, 50, 250, 200_000, 51_200, 500_000,
                "1500000", Set.of("SAVINGS", "LOANS", "MOBILE_MONEY", "GROUPS", "FIELD_APP", "CUSTOMER_APP"));
        seed("ENTERPRISE", "Enterprise", TenancyModel.SHARED_SCHEMA, null, null, null, null, null, null, null,
                "6000000", Set.of("SAVINGS", "LOANS", "MOBILE_MONEY", "GROUPS", "FIELD_APP", "CUSTOMER_APP", "OPEN_BANKING", "MULTI_ENTITY"));
    }

    private void seed(String code, String name, TenancyModel model, Integer clients, Integer loans, Integer branches,
                      Integer users, Integer sms, Integer storageMb, Integer apiCalls, String price, Set<String> features) {
        if (planRepository.findByCode(code).isPresent()) {
            return;
        }
        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setCode(code);
        plan.setName(name);
        plan.setTenancyModel(model);
        plan.setMaxClients(clients);
        plan.setMaxLoans(loans);
        plan.setMaxBranches(branches);
        plan.setMaxUsers(users);
        plan.setMaxSmsPerMonth(sms);
        plan.setMaxStorageMb(storageMb);
        plan.setMaxApiCallsPerDay(apiCalls);
        plan.setPrice(new BigDecimal(price));
        plan.setCurrency("TZS");
        plan.setFeatures(new java.util.HashSet<>(features));
        planRepository.save(plan);
        log.info("Created subscription plan {}", code);
    }
}
