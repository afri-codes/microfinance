package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Salary-based affordability for payroll loans (BP-45), answered by the payroll package: what stops this deduction, if anything. */
public interface PayrollGate {
    List<String> problems(UUID tenantId, UUID customerId, UUID applicationId, BigDecimal monthlyInstalment);
}
