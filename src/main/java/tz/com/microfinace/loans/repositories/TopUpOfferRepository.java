package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.TopUpOffer;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TopUpOfferRepository extends JpaRepository<TopUpOffer, UUID> {
    Optional<TopUpOffer> findFirstByTenantIdAndLoanIdAndStatusAndExpiresOnGreaterThanEqual(UUID tenantId, UUID loanId, TopUpOffer.Status status, LocalDate on);

    boolean existsByTenantIdAndLoanIdAndStatusInAndExpiresOnGreaterThanEqual(UUID tenantId, UUID loanId, Collection<TopUpOffer.Status> statuses, LocalDate on);

    List<TopUpOffer> findByTenantIdAndCampaignOrderByLoanNo(UUID tenantId, String campaign);

    List<TopUpOffer> findByTenantIdAndStatusAndExpiresOnBefore(UUID tenantId, TopUpOffer.Status status, LocalDate on);

    List<TopUpOffer> findByTenantIdAndCustomerIdAndStatusAndExpiresOnGreaterThanEqual(UUID tenantId, UUID customerId, TopUpOffer.Status status, LocalDate on);
}
