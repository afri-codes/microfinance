package tz.com.microfinace.payroll.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.payroll.entities.Employee;
import tz.com.microfinace.payroll.entities.Employer;
import tz.com.microfinace.payroll.services.Payroll;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Employer and payroll lending (BP-45): employers, enrolment, deduction schedules, employer remittances. */
@Tag(name = "Payroll Controller", description = "Employers and their scorecards, staff enrolment with verified salaries, deduction schedules, employer remittances and leavers")
@RestController
@RequestMapping("/api/payroll")
@RequiredArgsConstructor
public class PayrollController {
    private final Payroll service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Decision(Employer.Status status) {
    }

    public record Enrolment(Employee.Source source, List<Payroll.EnrolRow> rows) {
    }

    public record Exit(LocalDate on, String reason) {
    }

    @Operation(summary = "Employers", description = "With their scorecards")
    @Permission(name = "View Payroll Employers", code = "VIEW_PAYROLL_EMPLOYERS")
    @GetMapping("/employers")
    public ResponseEntity<?> employers(Authentication a) {
        return ok(service.employers(ctx(a)));
    }

    @Operation(summary = "Propose an employer", description = "Agreement, HR contact, payroll day, deduction cap, guarantee, scorecard facts")
    @Permission(name = "Propose Payroll Employer", code = "PROPOSE_PAYROLL_EMPLOYER")
    @PostMapping("/employers")
    public ResponseEntity<?> propose(@RequestBody Payroll.EmployerRequest body, Authentication a) {
        return ok(service.propose(body, ctx(a)));
    }

    @Operation(summary = "An employer", description = "Scorecard, staff, schedules, leavers with loans outstanding")
    @Permission(name = "View Payroll Employer", code = "VIEW_PAYROLL_EMPLOYER")
    @GetMapping("/employers/{id}")
    public ResponseEntity<?> employer(@PathVariable UUID id, Authentication a) {
        return ok(service.employerView(id, ctx(a)));
    }

    @Operation(summary = "Approve, suspend or reinstate an employer", description = "Approval by someone other than the proposer")
    @Permission(name = "Decide Payroll Employer", code = "DECIDE_PAYROLL_EMPLOYER")
    @PostMapping("/employers/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody Decision body, Authentication a) {
        return ok(service.decide(id, body.status(), ctx(a)));
    }

    @Operation(summary = "Enrol staff in bulk", description = "Customer number, staff number, verified net salary per row; from the payroll file or the employer's confirmation")
    @Permission(name = "Enrol Payroll Employees", code = "ENROL_PAYROLL_EMPLOYEES")
    @PostMapping("/employers/{id}/employees")
    public ResponseEntity<?> enrol(@PathVariable UUID id, @RequestBody Enrolment body, Authentication a) {
        return ok(service.enrol(id, body.source(), body.rows(), ctx(a)));
    }

    @Operation(summary = "Record a leaver", description = "Their payroll loans go to follow-up with the employee")
    @Permission(name = "Record Payroll Exit", code = "RECORD_PAYROLL_EXIT")
    @PostMapping("/employees/{id}/exit")
    public ResponseEntity<?> exit(@PathVariable UUID id, @RequestBody Exit body, Authentication a) {
        return ok(service.exit(id, body.on(), body.reason(), ctx(a)));
    }

    @Operation(summary = "Generate a cycle's deduction schedule", description = "What is due by the payroll date on each enrolled employee's payroll loans")
    @Permission(name = "Generate Deduction Schedule", code = "GENERATE_DEDUCTION_SCHEDULE")
    @PostMapping("/employers/{id}/schedules")
    public ResponseEntity<?> generate(@PathVariable UUID id, @RequestParam String period, Authentication a) {
        return ok(service.generate(id, period, ctx(a)));
    }

    @Operation(summary = "A deduction schedule", description = "With each line's reconciliation")
    @Permission(name = "View Deduction Schedule", code = "VIEW_DEDUCTION_SCHEDULE")
    @GetMapping("/schedules/{id}")
    public ResponseEntity<?> schedule(@PathVariable UUID id, Authentication a) {
        return ok(service.scheduleView(id, ctx(a)));
    }

    @Operation(summary = "Send the schedule to the employer (CSV)")
    @Permission(name = "Send Deduction Schedule", code = "SEND_DEDUCTION_SCHEDULE")
    @PostMapping(value = "/schedules/{id}/send", produces = "text/csv")
    public ResponseEntity<String> send(@PathVariable UUID id, Authentication a) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv")).body(service.send(id, ctx(a)));
    }

    @Operation(summary = "Apply the employer's remittance", description = "Bank reference, total, deduction file rows (staff number, amount); reconciled per line")
    @Permission(name = "Apply Payroll Remittance", code = "APPLY_PAYROLL_REMITTANCE")
    @PostMapping("/schedules/{id}/remittance")
    public ResponseEntity<?> remit(@PathVariable UUID id, @RequestBody Payroll.Remittance body, Authentication a) {
        return ok(service.remit(id, body, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
