package tz.com.microfinace.consolidation.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.consolidation.services.ConsolidationService;

import java.util.Map;
import java.util.UUID;

/** Groups of legal entities and the group close (BP-56, FR-TEN-12, FR-FIN-12). */
@Tag(name = "Group Finance Controller", description = "Groups, entities, inter-company accounts, matching, eliminations, consolidation, group close")
@RestController
@RequestMapping("/api/group-finance")
@RequiredArgsConstructor
public class GroupFinanceController {
    private final ConsolidationService service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Groups this institution is the parent of")
    @Permission(name = "View Entity Groups", code = "VIEW_ENTITY_GROUPS")
    @GetMapping("/groups")
    public ResponseEntity<?> groups(Authentication a) {
        return ok(service.groups(ctx(a)));
    }

    @Operation(summary = "Create a group", description = "This institution is the parent; group currency and inter-company tolerance")
    @Permission(name = "Create Entity Group", code = "CREATE_ENTITY_GROUP")
    @PostMapping("/groups")
    public ResponseEntity<?> create(@RequestBody ConsolidationService.GroupRequest body, Authentication a) {
        return ok(service.create(body, ctx(a)));
    }

    @Operation(summary = "A group", description = "Entities, inter-company accounts, closes")
    @Permission(name = "View Entity Group", code = "VIEW_ENTITY_GROUP")
    @GetMapping("/groups/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Invite a subsidiary", description = "By institution code with the ownership (over 50%); its staff accept")
    @Permission(name = "Invite Group Entity", code = "INVITE_GROUP_ENTITY")
    @PostMapping("/groups/{id}/entities")
    public ResponseEntity<?> invite(@PathVariable UUID id, @RequestBody ConsolidationService.InviteRequest body, Authentication a) {
        return ok(service.invite(id, body, ctx(a)));
    }

    @Operation(summary = "Set an entity's historical equity rate", description = "E.g. the rate on the acquisition date")
    @Permission(name = "Set Group Equity Rate", code = "SET_GROUP_EQUITY_RATE")
    @PutMapping("/groups/{id}/entities/{entityId}/equity-rate")
    public ResponseEntity<?> equityRate(@PathVariable UUID id, @PathVariable UUID entityId, @RequestBody ConsolidationService.EquityRateRequest body, Authentication a) {
        return ok(service.setEquityRate(id, entityId, body, ctx(a)));
    }

    @Operation(summary = "Map an inter-company account", description = "An entity's account with one counterparty: RECEIVABLE, PAYABLE, INCOME, EXPENSE, INVESTMENT, EQUITY")
    @Permission(name = "Map Inter-company Account", code = "MAP_IC_ACCOUNT")
    @PostMapping("/groups/{id}/ic-accounts")
    public ResponseEntity<?> map(@PathVariable UUID id, @RequestBody ConsolidationService.IcAccountRequest body, Authentication a) {
        return ok(service.mapAccount(id, body, ctx(a)));
    }

    @Operation(summary = "Invitations to join a group", description = "For this institution's staff")
    @Permission(name = "View Group Invitations", code = "VIEW_GROUP_INVITATIONS")
    @GetMapping("/invitations")
    public ResponseEntity<?> invitations(Authentication a) {
        return ok(service.invitations(ctx(a)));
    }

    @Operation(summary = "Accept or decline", description = "Accepting shares this institution's ledger with the group's parent")
    @Permission(name = "Answer Group Invitation", code = "ANSWER_GROUP_INVITATION")
    @PostMapping("/invitations/{id}/{answer}")
    public ResponseEntity<?> respond(@PathVariable UUID id, @PathVariable String answer, Authentication a) {
        return ok(service.respond(id, "accept".equals(answer), ctx(a)));
    }

    @Operation(summary = "Prepare the group close of a month", description = "Each entity's three books and period status, rates; again after corrections")
    @Permission(name = "Prepare Group Close", code = "PREPARE_GROUP_CLOSE")
    @PostMapping("/groups/{id}/closes")
    public ResponseEntity<?> prepare(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.prepare(id, body == null ? null : body.get("period"), ctx(a)));
    }

    @Operation(summary = "A group close", description = "Entities, rates, matches, eliminations, statements")
    @Permission(name = "View Group Close", code = "VIEW_GROUP_CLOSE")
    @GetMapping("/closes/{id}")
    public ResponseEntity<?> close(@PathVariable UUID id, Authentication a) {
        return ok(service.getClose(id, ctx(a)));
    }

    @Operation(summary = "Match inter-company balances", description = "In the group currency, within the tolerance")
    @Permission(name = "Match Inter-company", code = "MATCH_INTERCOMPANY")
    @PostMapping("/closes/{id}/match")
    public ResponseEntity<?> match(@PathVariable UUID id, Authentication a) {
        return ok(service.match(id, ctx(a)));
    }

    @Operation(summary = "Resolve a mismatch", description = "accept=true keeps the difference visible; false records the correction to make in the books")
    @Permission(name = "Resolve Inter-company Mismatch", code = "RESOLVE_IC_MISMATCH")
    @PostMapping("/closes/{id}/matches/{matchId}/resolve")
    public ResponseEntity<?> resolve(@PathVariable UUID id, @PathVariable UUID matchId, @RequestBody ConsolidationService.Resolution body, Authentication a) {
        return ok(service.resolve(id, matchId, body, ctx(a)));
    }

    @Operation(summary = "Propose eliminations", description = "From the matches; consolidation-only journals")
    @Permission(name = "Propose Eliminations", code = "PROPOSE_ELIMINATIONS")
    @PostMapping("/closes/{id}/eliminations")
    public ResponseEntity<?> propose(@PathVariable UUID id, Authentication a) {
        return ok(service.proposeEliminations(id, ctx(a)));
    }

    @Operation(summary = "Approve eliminations", description = "By someone other than who proposed them")
    @Permission(name = "Approve Eliminations", code = "APPROVE_ELIMINATIONS")
    @PostMapping("/closes/{id}/eliminations/approve")
    public ResponseEntity<?> approveEliminations(@PathVariable UUID id, Authentication a) {
        return ok(service.approveEliminations(id, ctx(a)));
    }

    @Operation(summary = "Translate and consolidate", description = "Closing, average and historical rates; translation reserve, goodwill, non-controlling interests")
    @Permission(name = "Consolidate Group", code = "CONSOLIDATE_GROUP")
    @PostMapping("/closes/{id}/consolidate")
    public ResponseEntity<?> consolidate(@PathVariable UUID id, Authentication a) {
        return ok(service.consolidate(id, ctx(a)));
    }

    @Operation(summary = "Approve the group close (CFO)", description = "Every entity closed and unchanged since; not the preparer or consolidator")
    @Permission(name = "Approve Group Close", code = "APPROVE_GROUP_CLOSE")
    @PostMapping("/closes/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, Authentication a) {
        return ok(service.approveClose(id, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
