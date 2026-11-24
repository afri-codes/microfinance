package tz.com.microfinace.agency.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import tz.com.microfinace.agency.entities.Agent;
import tz.com.microfinace.agency.services.AgentService;

import java.time.YearMonth;

/** Agent banking (BP-73): onboarding, e-float, customer cash-in and cash-out, commissions. */
@Tag(name = "Agent Controller", description = "Agents, e-float, customer cash-in and cash-out confirmed by the customer, commissions, risk")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/agents")
public class AgentController {
    private final AgentService agentService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record StatusRequest(Agent.Status status, String reason) {
    }

    public record CodeRequest(String code) {
    }

    @Operation(summary = "Onboard an agent", description = "KYB file, location, operator, limits, commission; pending until approved")
    @Permission(name = "Create Agent", code = "CREATE_AGENT")
    @PostMapping
    public ResponseEntity<?> create(@RequestBody AgentService.AgentRequest request, Authentication a) {
        return ok(agentService.create(request, ctx(a)));
    }

    @Operation(summary = "Agents")
    @Permission(name = "View Agents", code = "VIEW_AGENTS")
    @GetMapping
    public ResponseEntity<?> list(Authentication a) {
        return ok(agentService.list(ctx(a)));
    }

    @Operation(summary = "An agent", description = "E-float, today's volume, commission accrued, risk events")
    @Permission(name = "View Agent", code = "VIEW_AGENT")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(agentService.view(id, ctx(a)));
    }

    @Operation(summary = "Update an agent's details and limits")
    @Permission(name = "Update Agent", code = "UPDATE_AGENT")
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable UUID id, @RequestBody AgentService.AgentRequest request, Authentication a) {
        return ok(agentService.update(id, request, ctx(a)));
    }

    @Operation(summary = "Approve an agent", description = "KYB and training on file; not by who onboarded it")
    @Permission(name = "Approve Agent", code = "APPROVE_AGENT")
    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, Authentication a) {
        return ok(agentService.approve(id, ctx(a)));
    }

    @Operation(summary = "Suspend, re-activate or close an agent")
    @Permission(name = "Change Agent Status", code = "CHANGE_AGENT_STATUS")
    @PostMapping("/{id}/status")
    public ResponseEntity<?> status(@PathVariable UUID id, @RequestBody StatusRequest request, Authentication a) {
        return ok(agentService.changeStatus(id, request.status(), request.reason(), ctx(a)));
    }

    @Operation(summary = "Top up the e-float", description = "The agent brings cash or transfers to the branch")
    @Permission(name = "Top Up Agent Float", code = "TOP_UP_AGENT_FLOAT")
    @PostMapping("/{id}/float/top-up")
    public ResponseEntity<?> topUp(@PathVariable UUID id, @RequestBody AgentService.FloatRequest request, Authentication a) {
        return ok(agentService.topUp(id, request, ctx(a)));
    }

    @Operation(summary = "Pay out e-float", description = "Rebalancing: the agent takes float back as cash")
    @Permission(name = "Withdraw Agent Float", code = "WITHDRAW_AGENT_FLOAT")
    @PostMapping("/{id}/float/withdraw")
    public ResponseEntity<?> withdrawFloat(@PathVariable UUID id, @RequestBody AgentService.FloatRequest request, Authentication a) {
        return ok(agentService.withdrawFloat(id, request, ctx(a)));
    }

    @Operation(summary = "Start a customer cash-in or cash-out", description = "By the agent's operator; the customer gets a code to confirm")
    @Permission(name = "Agent Transaction", code = "AGENT_TRANSACTION")
    @PostMapping("/{id}/transactions")
    public ResponseEntity<?> initiate(@PathVariable UUID id, @RequestBody AgentService.TransactionRequestDto request, Authentication a) {
        return ok(agentService.initiate(id, request, ctx(a)));
    }

    @Operation(summary = "Confirm with the customer's code", description = "The customer's account or loan and the agent's e-float move together")
    @Permission(name = "Confirm Agent Transaction", code = "CONFIRM_AGENT_TRANSACTION")
    @PostMapping("/transactions/{transactionId}/confirm")
    public ResponseEntity<?> confirm(@PathVariable UUID transactionId, @RequestBody CodeRequest request, Authentication a) {
        return ok(agentService.confirm(transactionId, request.code(), ctx(a)));
    }

    @Operation(summary = "An agent's transactions")
    @Permission(name = "View Agent Transactions", code = "VIEW_AGENT_TRANSACTIONS")
    @GetMapping("/{id}/transactions")
    public ResponseEntity<?> transactions(@PathVariable UUID id, Authentication a) {
        return ok(agentService.transactions(id, ctx(a)));
    }

    @Operation(summary = "Pay commissions for a month", description = "Into each agent's e-float; once per agent and month")
    @Permission(name = "Pay Agent Commissions", code = "PAY_AGENT_COMMISSIONS")
    @PostMapping("/commissions/{month}")
    public ResponseEntity<?> pay(@PathVariable String month, Authentication a) {
        return ok(agentService.payCommissions(YearMonth.parse(month), ctx(a)));
    }

    @Operation(summary = "An agent's commission statements")
    @Permission(name = "View Agent Commissions", code = "VIEW_AGENT_COMMISSIONS")
    @GetMapping("/{id}/commissions")
    public ResponseEntity<?> commissions(@PathVariable UUID id, Authentication a) {
        return ok(agentService.commissions(id, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
