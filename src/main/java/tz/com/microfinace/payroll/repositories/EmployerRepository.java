package tz.com.microfinace.payroll.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.payroll.entities.Employer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EmployerRepository extends JpaRepository<Employer, UUID> {
    Optional<Employer> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndEmployerNo(UUID tenantId, String employerNo);

    List<Employer> findByTenantIdOrderByName(UUID tenantId);
}
