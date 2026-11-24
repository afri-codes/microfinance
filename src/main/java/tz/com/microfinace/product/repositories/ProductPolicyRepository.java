package tz.com.microfinace.product.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.product.entities.ProductPolicy;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProductPolicyRepository extends JpaRepository<ProductPolicy, UUID> {
    Optional<ProductPolicy> findByTenantId(UUID tenantId);
}
