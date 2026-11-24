package tz.com.microfinace.groups.controllers;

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
import tz.com.microfinace.groups.entities.*;
import tz.com.microfinace.groups.services.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Groups and village banks (BP-10), their meetings' collection sheets, VSLA cycles (BP-71) and scorecards (BP-32). */
@Tag(name = "Group Controller", description = "Group formation, members, officials, recognition, collection sheets, VSLA cycles, scorecard")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/groups")
public class GroupController {
    private final GroupService groupService;
    private final MeetingService meetingService;
    private final VslaService vslaService;
    private final GroupLoanService loanService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record MemberRequest(UUID customerId) {
    }

    public record ReasonRequest(String reason) {
    }

    public record FileRequest(UUID fileId) {
    }

    public record GuaranteeRequest(List<UUID> customerIds) {
    }

    public record StatusRequest(GroupStatus status, String reason) {
    }

    public record OpenMeetingRequest(@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, GroupMeeting.Kind kind) {
    }

    @Operation(summary = "Group rules", description = "Size, one borrowing group, training, fines, meeting dues, waterfall, loan eligibility")
    @Permission(name = "View Group Settings", code = "VIEW_GROUP_SETTINGS")
    @GetMapping("/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return ok(groupService.settings(ctx(a).tenantId()));
    }

    @Operation(summary = "Update group rules")
    @Permission(name = "Update Group Settings", code = "UPDATE_GROUP_SETTINGS")
    @PutMapping("/settings")
    public ResponseEntity<?> updateSettings(@RequestBody GroupSettings request, Authentication a) {
        return ok(groupService.updateSettings(request, ctx(a)));
    }

    @Operation(summary = "Register a group", description = "Solidarity group, village bank or VSLA, in FORMING")
    @Permission(name = "Create Group", code = "CREATE_GROUP")
    @PostMapping
    public ResponseEntity<?> create(@RequestBody GroupService.GroupRequest request, Authentication a) {
        return ok(groupService.create(request, ctx(a)));
    }

    @Operation(summary = "Groups")
    @Permission(name = "View Groups", code = "VIEW_GROUPS")
    @GetMapping
    public ResponseEntity<?> list(@RequestParam(required = false) GroupStatus status, Authentication a) {
        return ok(groupService.list(status, ctx(a)));
    }

    @Operation(summary = "Group detail", description = "Members, officials, funds and, while forming, what recognition still needs (W-14)")
    @Permission(name = "View Group", code = "VIEW_GROUP")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(groupService.view(id, ctx(a)));
    }

    @Operation(summary = "Update the group's meeting place and schedule")
    @Permission(name = "Update Group", code = "UPDATE_GROUP")
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable UUID id, @RequestBody GroupService.GroupRequest request, Authentication a) {
        return ok(groupService.update(id, request, ctx(a)));
    }

    @Operation(summary = "Groups of a customer")
    @Permission(name = "View Customer Groups", code = "VIEW_CUSTOMER_GROUPS")
    @GetMapping("/of-customer/{customerId}")
    public ResponseEntity<?> ofCustomer(@PathVariable UUID customerId, Authentication a) {
        return ok(groupService.groupsOf(customerId, ctx(a)));
    }

    @Operation(summary = "Add a member", description = "An active individual customer; size and one-borrowing-group rules")
    @Permission(name = "Add Group Member", code = "ADD_GROUP_MEMBER")
    @PostMapping("/{id}/members")
    public ResponseEntity<?> addMember(@PathVariable UUID id, @RequestBody MemberRequest request, Authentication a) {
        return ok(groupService.addMember(id, request.customerId(), ctx(a)));
    }

    @Operation(summary = "A member leaves", description = "Not while their group loan is running")
    @Permission(name = "Remove Group Member", code = "REMOVE_GROUP_MEMBER")
    @PostMapping("/{id}/members/{customerId}/leave")
    public ResponseEntity<?> removeMember(@PathVariable UUID id, @PathVariable UUID customerId, @RequestBody ReasonRequest request, Authentication a) {
        return ok(groupService.removeMember(id, customerId, request.reason(), ctx(a)));
    }

    @Operation(summary = "Elect officials", description = "Chair, treasurer and secretary, each with a term")
    @Permission(name = "Set Group Officials", code = "SET_GROUP_OFFICIALS")
    @PutMapping("/{id}/officials")
    public ResponseEntity<?> officials(@PathVariable UUID id, @RequestBody List<GroupService.Official> request, Authentication a) {
        return ok(groupService.officials(id, request, ctx(a)));
    }

    @Operation(summary = "Record the constitution and by-laws", description = "An uploaded file")
    @Permission(name = "Record Group Constitution", code = "RECORD_GROUP_CONSTITUTION")
    @PutMapping("/{id}/constitution")
    public ResponseEntity<?> constitution(@PathVariable UUID id, @RequestBody FileRequest request, Authentication a) {
        return ok(groupService.constitution(id, request.fileId(), ctx(a)));
    }

    @Operation(summary = "Members sign the social guarantee", description = "Empty list: every member present")
    @Permission(name = "Record Social Guarantee", code = "RECORD_SOCIAL_GUARANTEE")
    @PostMapping("/{id}/guarantee")
    public ResponseEntity<?> guarantee(@PathVariable UUID id, @RequestBody(required = false) GuaranteeRequest request, Authentication a) {
        return ok(groupService.signGuarantee(id, request == null ? null : request.customerIds(), ctx(a)));
    }

    @Operation(summary = "Recognise the group", description = "Branch manager, not the group's officer; size, officials, constitution, training, guarantee")
    @Permission(name = "Recognise Group", code = "RECOGNISE_GROUP")
    @PostMapping("/{id}/recognise")
    public ResponseEntity<?> recognise(@PathVariable UUID id, @RequestBody(required = false) ReasonRequest request, Authentication a) {
        return ok(groupService.recognise(id, request == null ? null : request.reason(), ctx(a)));
    }

    @Operation(summary = "Suspend, re-activate or close a group")
    @Permission(name = "Change Group Status", code = "CHANGE_GROUP_STATUS")
    @PostMapping("/{id}/status")
    public ResponseEntity<?> status(@PathVariable UUID id, @RequestBody StatusRequest request, Authentication a) {
        return ok(groupService.changeStatus(id, request.status(), request.reason(), ctx(a)));
    }

    @Operation(summary = "Collection sheet", description = "Each member's instalments due with arrears, savings and fund dues (FR-GRP-03)")
    @Permission(name = "View Collection Sheet", code = "VIEW_COLLECTION_SHEET")
    @GetMapping("/{id}/collection-sheet")
    public ResponseEntity<?> sheet(@PathVariable UUID id, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                   Authentication a) {
        return ok(meetingService.sheet(id, date, ctx(a)));
    }

    @Operation(summary = "Open a meeting or training session", description = "Prefilled from the collection sheet")
    @Permission(name = "Run Group Meeting", code = "RUN_GROUP_MEETING")
    @PostMapping("/{id}/meetings")
    public ResponseEntity<?> openMeeting(@PathVariable UUID id, @RequestBody(required = false) OpenMeetingRequest request, Authentication a) {
        return ok(meetingService.open(id, request == null ? null : request.date(), request == null ? null : request.kind(), ctx(a)));
    }

    @Operation(summary = "Meetings of a group")
    @Permission(name = "View Group Meetings", code = "VIEW_GROUP_MEETINGS")
    @GetMapping("/{id}/meetings")
    public ResponseEntity<?> meetings(@PathVariable UUID id, Authentication a) {
        return ok(meetingService.meetings(id, ctx(a)));
    }

    @Operation(summary = "Start a VSLA cycle", description = "Share price, shares per meeting, social fund, service charge, loan multiple, dates")
    @Permission(name = "Start VSLA Cycle", code = "START_VSLA_CYCLE")
    @PostMapping("/{id}/vsla/cycles")
    public ResponseEntity<?> startCycle(@PathVariable UUID id, @RequestBody VslaService.CycleRequest request, Authentication a) {
        return ok(vslaService.start(id, request, ctx(a)));
    }

    @Operation(summary = "VSLA ledger", description = "Box cash, social fund, loans out, each member's shares and the share value so far")
    @Permission(name = "View VSLA Ledger", code = "VIEW_VSLA_LEDGER")
    @GetMapping("/{id}/vsla/ledger")
    public ResponseEntity<?> ledger(@PathVariable UUID id, Authentication a) {
        return ok(vslaService.ledger(id, ctx(a)));
    }

    @Operation(summary = "Share out the cycle", description = "All internal loans repaid; not by who started the cycle")
    @Permission(name = "VSLA Share Out", code = "VSLA_SHARE_OUT")
    @PostMapping("/{id}/vsla/share-out")
    public ResponseEntity<?> shareOut(@PathVariable UUID id, Authentication a) {
        return ok(vslaService.shareOut(id, ctx(a)));
    }

    @Operation(summary = "Group scorecard", description = "PAR, repayment and attendance; next cycle and graduation recommendations")
    @Permission(name = "View Group Scorecard", code = "VIEW_GROUP_SCORECARD")
    @GetMapping("/{id}/scorecard")
    public ResponseEntity<?> scorecard(@PathVariable UUID id, Authentication a) {
        return ok(loanService.scorecard(id, ctx(a)));
    }

    @Operation(summary = "Apply for a group loan", description = "Member requests endorsed at a meeting; group rules leave members out with the reason")
    @Permission(name = "Apply Group Loan", code = "APPLY_GROUP_LOAN")
    @PostMapping("/{id}/loan-applications")
    public ResponseEntity<?> apply(@PathVariable UUID id, @RequestBody GroupLoanService.GroupLoanRequest request, Authentication a) {
        return ok(loanService.apply(id, request, ctx(a)));
    }

    @Operation(summary = "Group loan applications of a group")
    @Permission(name = "View Group Loan Applications", code = "VIEW_GROUP_LOAN_APPLICATIONS")
    @GetMapping("/{id}/loan-applications")
    public ResponseEntity<?> applications(@PathVariable UUID id, Authentication a) {
        return ok(loanService.ofGroup(id, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
