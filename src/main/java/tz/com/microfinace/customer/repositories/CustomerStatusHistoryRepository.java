package tz.com.microfinace.customer.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.customer.entities.CustomerStatusHistory;

import java.util.List;
import java.util.UUID;

@Repository
public interface CustomerStatusHistoryRepository extends JpaRepository<CustomerStatusHistory, UUID> {
    List<CustomerStatusHistory> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);
}
