package tz.com.microfinace.product.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.product.entities.Product;
import tz.com.microfinace.product.entities.ProductFamily;
import tz.com.microfinace.product.entities.ProductStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProductRepository extends JpaRepository<Product, UUID> {
    Optional<Product> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndCodeIgnoreCase(UUID tenantId, String code);

    @Query("select p from Product p where p.tenantId = :tenantId and (:family is null or p.family = :family)"
            + " and (:status is null or p.status = :status) order by p.code")
    List<Product> search(@Param("tenantId") UUID tenantId, @Param("family") ProductFamily family, @Param("status") ProductStatus status);
}
