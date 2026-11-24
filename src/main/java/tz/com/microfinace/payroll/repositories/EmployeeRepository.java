package tz.com.microfinace.payroll.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.payroll.entities.Employee;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EmployeeRepository extends JpaRepository<Employee, UUID> {
    Optional<Employee> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Employee> findByEmployerIdAndStaffNo(UUID employerId, String staffNo);

    Optional<Employee> findFirstByTenantIdAndCustomerIdAndStatus(UUID tenantId, UUID customerId, Employee.Status status);

    List<Employee> findByEmployerIdOrderByStaffNo(UUID employerId);

    List<Employee> findByEmployerIdAndStatus(UUID employerId, Employee.Status status);
}
