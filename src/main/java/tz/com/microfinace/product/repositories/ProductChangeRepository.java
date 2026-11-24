package tz.com.microfinace.product.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.product.entities.ProductChange;

import java.util.List;
import java.util.UUID;

@Repository
public interface ProductChangeRepository extends JpaRepository<ProductChange, UUID> {
    List<ProductChange> findByProductIdOrderByCreatedAtDesc(UUID productId);
}
