package tz.com.microfinace.payroll.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.loans.services.PayrollGate;
import tz.com.microfinace.payroll.entities.*;
import tz.com.microfinace.payroll.repositories.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

/**
 * Employer and payroll lending (BP-45). An employer is onboarded with its agreement, payroll day and deduction cap and
 * approved by a second person; its staff are enrolled with a verified net salary. A payroll loan (product category
 * SALARY) passes only within the cap: all its holder's payroll deductions at most the cap's share of net salary. Each
 * cycle a deduction schedule goes to the employer; its lump-sum remittance with a deduction file is applied per
 * employee to their loans and reconciled, expected against received; shortfalls, unknown staff numbers and staff who
 * left with loans outstanding are listed for follow-up, and each employer is scored on its record.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Payroll implements PayrollGate {
    static final int SALARY_FRESH_DAYS = 180;
    static final String SUSPENSE = "2410";

    private final EmployerRepository employerRepository;
    private final EmployeeRepository employeeRepository;
    private final DeductionScheduleRepository scheduleRepository;
    private final DeductionLineRepository lineRepository;
    private final LoanService loanService;
    private final LoanBook loanBook;
    private final PostingService postingService;
    @PersistenceContext
    private EntityManager entityManager;

    public record EmployerRequest(String name, String registrationNo, String sector, UUID agreementFileId, String hrContactName, String hrContactPhone,
                                  String hrContactEmail, Integer payrollDay, BigDecimal deductionCapPercent, Boolean employerGuarantee, Integer yearsInOperation,
                                  Integer employees, UUID branchId) {
    }

    public record EnrolRow(String customerNo, String staffNo, BigDecimal netSalary) {
    }

    public record EnrolResult(String customerNo, String staffNo, String outcome) {
    }

    public record RemittanceRow(String staffNo, BigDecimal amount) {
    }

    public record Remittance(String reference, BigDecimal total, List<RemittanceRow> rows) {
    }

    public record ScheduleView(DeductionSchedule schedule, List<DeductionLine> lines) {
    }

    // ---------------------------------------------------------------- employers

    @Transactional
    public Employer propose(EmployerRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || blank(r.name()) || blank(r.registrationNo()) || r.agreementFileId() == null || blank(r.hrContactName()) || r.payrollDay() == null
                || r.deductionCapPercent() == null || r.branchId() == null) {
            throw new AfriException("Give the employer's name, registration, the signed agreement, the HR contact, the payroll day, the deduction cap and the branch",
                    ResponseEnum.VALIDATION_ERROR);
        }
        if (r.payrollDay() < 1 || r.payrollDay() > 28) throw new AfriException("The payroll day is 1 to 28", ResponseEnum.VALIDATION_ERROR);
        if (r.deductionCapPercent().signum() <= 0 || r.deductionCapPercent().compareTo(BigDecimal.valueOf(66)) > 0) {
            throw new AfriException("The deduction cap is above 0 and at most two thirds of net salary", ResponseEnum.VALIDATION_ERROR);
        }
        requireFile(tenantId, r.agreementFileId());
        Employer e = new Employer();
        e.setTenantId(tenantId);
        e.setEmployerNo(DocumentNumbers.next("EMP", no -> employerRepository.existsByTenantIdAndEmployerNo(tenantId, no)));
        e.setName(r.name().trim());
        e.setRegistrationNo(r.registrationNo().trim());
        e.setSector(blank(r.sector()) ? null : r.sector().trim());
        e.setAgreementFileId(r.agreementFileId());
        e.setHrContactName(r.hrContactName().trim());
        e.setHrContactPhone(blank(r.hrContactPhone()) ? null : r.hrContactPhone().trim());
        e.setHrContactEmail(blank(r.hrContactEmail()) ? null : r.hrContactEmail().trim());
        e.setPayrollDay(r.payrollDay());
        e.setDeductionCapPercent(r.deductionCapPercent());
        e.setEmployerGuarantee(Boolean.TRUE.equals(r.employerGuarantee()));
        e.setYearsInOperation(r.yearsInOperation() == null ? 0 : r.yearsInOperation());
        e.setEmployees(r.employees() == null ? 0 : r.employees());
        e.setBranchId(r.branchId());
        e.setProposedBy(ctx.userId());
        e.setCreatedBy(ctx.userId());
        return employerRepository.save(e);
    }

    @Transactional
    public Employer decide(UUID id, Employer.Status to, AuthContext ctx) {
        Employer e = employer(id, ctx);
        if (to == Employer.Status.ACTIVE && e.getStatus() == Employer.Status.PROPOSED) {
            AccessChangeRequest.requireDifferent(e.getProposedBy(), ctx.userId());
            e.setApprovedBy(ctx.userId());
            e.setApprovedAt(LocalDateTime.now());
        } else if (!(to == Employer.Status.SUSPENDED && e.getStatus() == Employer.Status.ACTIVE) && !(to == Employer.Status.ACTIVE && e.getStatus() == Employer.Status.SUSPENDED)) {
            throw new AfriException("The employer is " + e.getStatus() + " and cannot become " + to, ResponseEnum.VALIDATION_ERROR);
        }
        e.setStatus(to);
        return employerRepository.save(e);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> employers(AuthContext ctx) {
        return employerRepository.findByTenantIdOrderByName(requireTenant(ctx)).stream().map(this::scorecard).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> employerView(UUID id, AuthContext ctx) {
        Employer e = employer(id, ctx);
        Map<String, Object> out = new LinkedHashMap<>(scorecard(e));
        out.put("employees", employeeRepository.findByEmployerIdOrderByStaffNo(e.getId()));
        out.put("schedules", scheduleRepository.findByEmployerIdOrderByPeriodDesc(e.getId()));
        out.put("exitsWithLoans", exitsWithLoans(e));
        return out;
    }

    // ---------------------------------------------------------------- employees

    /** Bulk enrolment from the payroll file (or the employer's confirmation): one outcome per row. */
    @Transactional
    public List<EnrolResult> enrol(UUID employerId, Employee.Source source, List<EnrolRow> rows, AuthContext ctx) {
        Employer e = employer(employerId, ctx);
        if (e.getStatus() != Employer.Status.ACTIVE) throw new AfriException("The employer is " + e.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (source == null || rows == null || rows.isEmpty()) throw new AfriException("Give the verification source and the rows", ResponseEnum.VALIDATION_ERROR);
        List<EnrolResult> out = new ArrayList<>();
        for (EnrolRow r : rows) {
            if (r == null || blank(r.customerNo()) || blank(r.staffNo()) || r.netSalary() == null || r.netSalary().signum() <= 0) {
                out.add(new EnrolResult(r == null ? null : r.customerNo(), r == null ? null : r.staffNo(), "REFUSED: customer number, staff number and a positive net salary"));
                continue;
            }
            UUID customerId = entityManager.createQuery("select c.id from Customer c where c.tenantId = :t and c.customerNo = :n", UUID.class)
                    .setParameter("t", e.getTenantId()).setParameter("n", r.customerNo().trim()).getResultList().stream().findFirst().orElse(null);
            if (customerId == null) {
                out.add(new EnrolResult(r.customerNo(), r.staffNo(), "REFUSED: no such customer"));
                continue;
            }
            Optional<Employee> elsewhere = employeeRepository.findFirstByTenantIdAndCustomerIdAndStatus(e.getTenantId(), customerId, Employee.Status.ACTIVE)
                    .filter(x -> !x.getEmployerId().equals(e.getId()));
            if (elsewhere.isPresent()) {
                out.add(new EnrolResult(r.customerNo(), r.staffNo(), "REFUSED: already enrolled with another employer"));
                continue;
            }
            Employee x = employeeRepository.findByEmployerIdAndStaffNo(e.getId(), r.staffNo().trim()).orElseGet(Employee::new);
            boolean update = x.getId() != null;
            if (update && !x.getCustomerId().equals(customerId)) {
                out.add(new EnrolResult(r.customerNo(), r.staffNo(), "REFUSED: staff number belongs to another customer"));
                continue;
            }
            x.setTenantId(e.getTenantId());
            x.setEmployerId(e.getId());
            x.setCustomerId(customerId);
            x.setStaffNo(r.staffNo().trim());
            x.setNetSalary(r.netSalary());
            x.setSalaryVerifiedOn(LocalDate.now());
            x.setVerificationSource(source);
            x.setStatus(Employee.Status.ACTIVE);
            x.setExitedOn(null);
            x.setExitReason(null);
            x.setCreatedBy(ctx.userId());
            employeeRepository.save(x);
            out.add(new EnrolResult(r.customerNo(), r.staffNo(), update ? "SALARY_UPDATED" : "ENROLLED"));
        }
        return out;
    }

    /** The employer reports a leaver: their loans can no longer be deducted and go to follow-up with the employee. */
    @Transactional
    public Map<String, Object> exit(UUID employeeId, LocalDate on, String reason, AuthContext ctx) {
        Employee x = employeeRepository.findByIdAndTenantId(employeeId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Employee not found", ResponseEnum.NOT_FOUND));
        if (x.getStatus() != Employee.Status.ACTIVE) throw new AfriException("The employee has already left", ResponseEnum.VALIDATION_ERROR);
        if (blank(reason)) throw new AfriException("Give the reason (resigned, dismissed, retired, died)", ResponseEnum.VALIDATION_ERROR);
        x.setStatus(Employee.Status.EXITED);
        x.setExitedOn(on == null ? LocalDate.now() : on);
        x.setExitReason(reason.trim());
        employeeRepository.save(x);
        List<Object[]> loans = salaryLoans(x.getTenantId(), x.getCustomerId());
        log.info("PAYROLL_EXIT {} left {} with {} payroll loan(s) outstanding", x.getStaffNo(), x.getEmployerId(), loans.size());
        return Map.of("employee", x, "loansToFollowUp", loans.stream().map(l -> l[1]).toList());
    }

    // ---------------------------------------------------------------- affordability (PayrollGate)

    @Override
    @Transactional(readOnly = true)
    public List<String> problems(UUID tenantId, UUID customerId, UUID applicationId, BigDecimal monthlyInstalment) {
        Employee x = employeeRepository.findFirstByTenantIdAndCustomerIdAndStatus(tenantId, customerId, Employee.Status.ACTIVE).orElse(null);
        if (x == null) return List.of("the customer is not enrolled with an employer for payroll lending");
        Employer e = employerRepository.findById(x.getEmployerId()).orElseThrow();
        List<String> out = new ArrayList<>();
        if (e.getStatus() != Employer.Status.ACTIVE) out.add("the employer " + e.getName() + " is " + e.getStatus());
        if (x.getSalaryVerifiedOn().isBefore(LocalDate.now().minusDays(SALARY_FRESH_DAYS))) out.add("the salary was last verified on " + x.getSalaryVerifiedOn() + ": verify it again");
        BigDecimal existing = BigDecimal.ZERO;
        for (Object[] l : salaryLoans(tenantId, customerId)) existing = existing.add((BigDecimal) l[2]);
        BigDecimal cap = x.getNetSalary().multiply(e.getDeductionCapPercent()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        if (existing.add(monthlyInstalment).compareTo(cap) > 0) {
            out.add("payroll deductions would be " + existing.add(monthlyInstalment).toPlainString() + " a month, above " + e.getDeductionCapPercent().stripTrailingZeros()
                    .toPlainString() + "% of the net salary (" + cap.toPlainString() + ")");
        }
        return out;
    }

    // ---------------------------------------------------------------- deduction schedules and remittances

    /** What is due by the payroll date on each enrolled employee's payroll loans. */
    @Transactional
    public ScheduleView generate(UUID employerId, String period, AuthContext ctx) {
        Employer e = employer(employerId, ctx);
        if (e.getStatus() != Employer.Status.ACTIVE) throw new AfriException("The employer is " + e.getStatus(), ResponseEnum.VALIDATION_ERROR);
        YearMonth month;
        try {
            month = YearMonth.parse(period);
        } catch (RuntimeException ex) {
            throw new AfriException("Give the period as YYYY-MM", ResponseEnum.VALIDATION_ERROR);
        }
        if (scheduleRepository.findByEmployerIdAndPeriod(e.getId(), month.toString()).isPresent()) throw new AfriException("The " + month + " schedule exists", ResponseEnum.VALIDATION_ERROR);
        LocalDate payday = month.atDay(e.getPayrollDay());
        DeductionSchedule s = new DeductionSchedule();
        s.setTenantId(e.getTenantId());
        s.setEmployerId(e.getId());
        s.setPeriod(month.toString());
        s.setPayrollDate(payday);
        s.setExpected(BigDecimal.ZERO);
        s.setCreatedBy(ctx.userId());
        s = scheduleRepository.save(s);
        List<DeductionLine> lines = new ArrayList<>();
        for (Employee x : employeeRepository.findByEmployerIdAndStatus(e.getId(), Employee.Status.ACTIVE)) {
            for (Object[] l : salaryLoans(e.getTenantId(), x.getCustomerId())) {
                BigDecimal due = entityManager.createQuery("select coalesce(sum(i.principalDue - i.principalPaid + i.interestDue - i.interestPaid + i.feeDue - i.feePaid"
                        + " + i.penaltyDue - i.penaltyPaid), 0) from LoanInstalment i where i.loanId = :l and i.dueDate <= :d", BigDecimal.class)
                        .setParameter("l", l[0]).setParameter("d", payday).getSingleResult();
                if (due == null || due.signum() <= 0) continue;
                DeductionLine line = new DeductionLine();
                line.setScheduleId(s.getId());
                line.setEmployeeId(x.getId());
                line.setStaffNo(x.getStaffNo());
                line.setLoanId((UUID) l[0]);
                line.setLoanNo((String) l[1]);
                line.setExpected(due);
                lines.add(lineRepository.save(line));
            }
        }
        s.setExpected(lines.stream().map(DeductionLine::getExpected).reduce(BigDecimal.ZERO, BigDecimal::add));
        return new ScheduleView(scheduleRepository.save(s), lines);
    }

    /** Sent to the employer's HR: the file it deducts from (staff number, loan, amount). */
    @Transactional
    public String send(UUID scheduleId, AuthContext ctx) {
        DeductionSchedule s = schedule(scheduleId, ctx);
        if (s.getStatus() == DeductionSchedule.Status.GENERATED) {
            s.setStatus(DeductionSchedule.Status.SENT);
            s.setSentAt(LocalDateTime.now());
            scheduleRepository.save(s);
        }
        StringBuilder csv = new StringBuilder("staff_no,loan_no,amount\r\n");
        for (DeductionLine l : lineRepository.findByScheduleIdOrderByStaffNo(s.getId())) csv.append(l.getStaffNo()).append(',').append(l.getLoanNo()).append(',').append(l.getExpected().toPlainString()).append("\r\n");
        return csv.toString();
    }

    /**
     * The employer's lump sum with its deduction file: each employee's amount repays their loans (expected first, any
     * extra paid ahead on the last); an unknown staff number goes to suspense; each line is reconciled.
     */
    @Transactional
    public ScheduleView remit(UUID scheduleId, Remittance r, AuthContext ctx) {
        DeductionSchedule s = schedule(scheduleId, ctx);
        if (s.getStatus() != DeductionSchedule.Status.SENT) throw new AfriException("The schedule is " + s.getStatus() + "; send it to the employer first", ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.reference()) || r.total() == null || r.rows() == null) throw new AfriException("Give the bank reference, the total and the deduction file rows", ResponseEnum.VALIDATION_ERROR);
        BigDecimal rows = r.rows().stream().map(RemittanceRow::amount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (rows.compareTo(r.total()) != 0) throw new AfriException("The file's rows add up to " + rows.toPlainString() + ", not the " + r.total().toPlainString() + " received", ResponseEnum.VALIDATION_ERROR);
        Employer e = employerRepository.findById(s.getEmployerId()).orElseThrow();
        List<DeductionLine> lines = lineRepository.findByScheduleIdOrderByStaffNo(s.getId());
        Map<String, BigDecimal> byStaff = new LinkedHashMap<>();
        for (RemittanceRow row : r.rows()) if (row.staffNo() != null && row.amount() != null && row.amount().signum() > 0) byStaff.merge(row.staffNo().trim(), row.amount(), BigDecimal::add);
        BigDecimal unknown = BigDecimal.ZERO;
        for (Map.Entry<String, BigDecimal> staff : byStaff.entrySet()) {
            List<DeductionLine> mine = lines.stream().filter(l -> l.getStaffNo().equals(staff.getKey())).toList();
            if (mine.isEmpty()) {
                unknown = unknown.add(staff.getValue());
                continue;
            }
            BigDecimal left = staff.getValue();
            for (int k = 0; k < mine.size(); k++) {
                DeductionLine l = mine.get(k);
                BigDecimal take = k == mine.size() - 1 ? left : left.min(l.getExpected());
                if (take.signum() <= 0) continue;
                loanService.repay(l.getLoanId(), new RepaymentRequest(take, Channel.BANK, r.reference().trim() + "/" + l.getStaffNo(),
                        "Payroll deduction " + s.getPeriod() + " via " + e.getName()), "PAYROLL:" + l.getId(), ctx);
                l.setReceived(take);
                left = left.subtract(take);
            }
        }
        if (unknown.signum() > 0) { // money received for staff numbers not on the schedule: held until identified
            String bank = loanBook.channel(s.getTenantId(), e.getBranchId(), Channel.BANK, ctx.userId(), true, unknown, null).accountCode();
            postingService.post(new PostingService.Posting(s.getTenantId(), "PAYROLL_SUSPENSE:" + s.getId(), "PAYROLL_UNIDENTIFIED", LocalDate.now(),
                    "Payroll remittance " + r.reference().trim() + " from " + e.getName() + ": staff numbers not on the " + s.getPeriod() + " schedule", null,
                    List.of(PostingService.Line.debit(bank, e.getBranchId(), unknown), PostingService.Line.credit(SUSPENSE, e.getBranchId(), unknown)), ctx.userId()));
        }
        boolean allPaid = true;
        for (DeductionLine l : lines) {
            BigDecimal got = l.getReceived() == null ? BigDecimal.ZERO : l.getReceived();
            l.setStatus(got.compareTo(l.getExpected()) >= 0 ? DeductionLine.Status.PAID : got.signum() > 0 ? DeductionLine.Status.SHORT : DeductionLine.Status.UNPAID);
            if (l.getStatus() != DeductionLine.Status.PAID) {
                allPaid = false;
                l.setNote("Short by " + l.getExpected().subtract(got).toPlainString() + ": follow up with the employer and the employee");
            }
            lineRepository.save(l);
        }
        s.setReceived(r.total());
        s.setRemittanceReference(r.reference().trim());
        s.setRemittedAt(LocalDateTime.now());
        s.setStatus(allPaid ? DeductionSchedule.Status.REMITTED : DeductionSchedule.Status.PARTIAL);
        if (unknown.signum() > 0) log.warn("PAYROLL_UNIDENTIFIED {} from {}: {} to suspense", r.reference(), e.getName(), unknown);
        return new ScheduleView(scheduleRepository.save(s), lines);
    }

    @Transactional(readOnly = true)
    public ScheduleView scheduleView(UUID id, AuthContext ctx) {
        DeductionSchedule s = schedule(id, ctx);
        return new ScheduleView(s, lineRepository.findByScheduleIdOrderByStaffNo(s.getId()));
    }

    // ---------------------------------------------------------------- helpers

    /** The employer's record: what was asked and received over its cycles, its leavers with loans, and a grade. */
    Map<String, Object> scorecard(Employer e) {
        List<DeductionSchedule> cycles = scheduleRepository.findByEmployerIdOrderByPeriodDesc(e.getId()).stream()
                .filter(s -> s.getStatus() == DeductionSchedule.Status.REMITTED || s.getStatus() == DeductionSchedule.Status.PARTIAL).toList();
        BigDecimal expected = cycles.stream().map(DeductionSchedule::getExpected).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal received = cycles.stream().map(s -> s.getReceived() == null ? BigDecimal.ZERO : s.getReceived()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal shortfall = expected.signum() == 0 ? BigDecimal.ZERO
                : expected.subtract(received).max(BigDecimal.ZERO).multiply(BigDecimal.valueOf(100)).divide(expected, 2, RoundingMode.HALF_UP);
        String grade = e.getYearsInOperation() >= 5 && e.getEmployees() >= 50 && shortfall.compareTo(BigDecimal.valueOf(2)) <= 0 ? "A"
                : e.getYearsInOperation() >= 2 && shortfall.compareTo(BigDecimal.TEN) <= 0 ? "B" : "C";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("employer", e);
        out.put("cycles", cycles.size());
        out.put("expected", expected);
        out.put("received", received);
        out.put("shortfallPercent", shortfall);
        out.put("grade", grade);
        return out;
    }

    private List<String> exitsWithLoans(Employer e) {
        List<String> out = new ArrayList<>();
        for (Employee x : employeeRepository.findByEmployerIdAndStatus(e.getId(), Employee.Status.EXITED)) {
            for (Object[] l : salaryLoans(e.getTenantId(), x.getCustomerId())) out.add(x.getStaffNo() + " left " + x.getExitedOn() + " with " + l[1] + " outstanding");
        }
        return out;
    }

    /** The customer's active payroll loans: id, number, monthly instalment. */
    private List<Object[]> salaryLoans(UUID tenantId, UUID customerId) {
        List<Object[]> loans = entityManager.createQuery("select l.id, l.loanNo, l.frequency from Loan l, Product p where p.id = l.productId and l.tenantId = :t"
                        + " and l.customerId = :c and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE"
                        + " and p.category = tz.com.microfinace.product.entities.ProductCategory.SALARY", Object[].class)
                .setParameter("t", tenantId).setParameter("c", customerId).getResultList();
        List<Object[]> out = new ArrayList<>();
        for (Object[] l : loans) {
            BigDecimal instalment = entityManager.createQuery("select coalesce(max(i.principalDue + i.interestDue + i.feeDue), 0) from LoanInstalment i where i.loanId = :l",
                    BigDecimal.class).setParameter("l", l[0]).getSingleResult();
            int perYear = ((tz.com.microfinace.product.entities.RepaymentFrequency) l[2]).periodsPerYear();
            out.add(new Object[]{l[0], l[1], instalment.multiply(BigDecimal.valueOf(perYear)).divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP)});
        }
        return out;
    }

    private Employer employer(UUID id, AuthContext ctx) {
        return employerRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Employer not found", ResponseEnum.NOT_FOUND));
    }

    private DeductionSchedule schedule(UUID id, AuthContext ctx) {
        return scheduleRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Schedule not found", ResponseEnum.NOT_FOUND));
    }

    private void requireFile(UUID tenantId, UUID fileId) {
        Long n = entityManager.createQuery("select count(u) from Upload u where u.id = :id and u.tenantId = :t", Long.class)
                .setParameter("id", fileId).setParameter("t", tenantId).getSingleResult();
        if (n == 0) throw new AfriException("File " + fileId + " not found", ResponseEnum.NOT_FOUND);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
