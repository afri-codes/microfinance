package tz.com.microfinace.auth.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import tz.com.microfinace.auth.dto.*;
import tz.com.microfinace.auth.entities.ApprovalStatus;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.AuthenticationService;
import tz.com.microfinace.auth.services.UserService;

import java.util.UUID;

/** Staff accounts of the caller's institution. Creating a user and changing a user's roles need a second person. */
@Tag(name = "User Controller", description = "Staff accounts, approvals, lock/unlock and role changes")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/users")
public class UserController {
    private final UserService userService;
    private final AuthenticationService authenticationService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Register a user (maker)", description = "The user and the requested roles wait for a different user's approval")
    @Permission(name = "Register User", code = "REGISTER_USER")
    @PostMapping
    public ResponseEntity<?> createUser(@RequestBody @Valid UserDto userDto, Authentication authentication) {
        return apiResponseUtil.getResponse(userService.createUser(userDto, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a new user (checker)", description = "Refused if you registered the user; sends the activation link")
    @Permission(name = "Approve User", code = "APPROVE_USER")
    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approveUser(@PathVariable UUID id, @RequestBody(required = false) @Valid DecisionDto decision,
                                         Authentication authentication) {
        return apiResponseUtil.getResponse(userService.approveUser(id, comment(decision), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a new user (checker)")
    @Permission(name = "Reject User", code = "REJECT_USER")
    @PostMapping("/{id}/reject")
    public ResponseEntity<?> rejectUser(@PathVariable UUID id, @RequestBody(required = false) @Valid DecisionDto decision,
                                        Authentication authentication) {
        return apiResponseUtil.getResponse(userService.rejectUser(id, comment(decision), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update user information", description = "Names, mobile number and branch; roles change through PUT /{id}/roles")
    @Permission(name = "Update User Information", code = "UPDATE_USER")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateUser(@PathVariable UUID id, @RequestBody @Valid UserDto userDto, Authentication authentication) {
        return apiResponseUtil.getResponse(userService.updateUser(id, userDto, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a role change (maker)", description = "ids = the complete new set of role ids; applied when a different user approves")
    @Permission(name = "Request User Role Change", code = "REQUEST_USER_ROLE_CHANGE")
    @PutMapping("/{id}/roles")
    public ResponseEntity<?> changeRoles(@PathVariable UUID id, @RequestBody @Valid AccessChangeDto dto, Authentication authentication) {
        return apiResponseUtil.getResponse(userService.requestRoleChange(id, dto, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Lock a user account", description = "Also ends all the user's sessions")
    @Permission(name = "Lock User Account", code = "LOCK_USER_ACCOUNT")
    @PutMapping("/lock/{userId}")
    public ResponseEntity<?> lockUser(@PathVariable UUID userId, Authentication authentication) {
        return apiResponseUtil.getResponse(userService.lockUser(userId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Unlock a user account")
    @Permission(name = "UnLock User Account", code = "UNLOCK_USER_ACCOUNT")
    @PutMapping("/unlock/{userId}")
    public ResponseEntity<?> unlockUser(@PathVariable UUID userId, Authentication authentication) {
        return apiResponseUtil.getResponse(userService.unlockUser(userId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reset a user's MFA", description = "Lost phone: removes the authenticator app; the user adds a new one at the next sign-in")
    @Permission(name = "Reset User MFA", code = "RESET_USER_MFA")
    @PostMapping("/{userId}/mfa/reset")
    public ResponseEntity<?> resetMfa(@PathVariable UUID userId, Authentication authentication) {
        return apiResponseUtil.getResponse(userService.resetMfa(userId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "List users", description = "Optionally filter by approval status, e.g. PENDING_APPROVAL for the approval inbox")
    @Permission(name = "Get All Users", code = "GET_ALL_USERS")
    @GetMapping
    public ResponseEntity<?> getUsers(@RequestParam(required = false) ApprovalStatus approvalStatus,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size,
                                      Authentication authentication) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 200), Sort.by("createdAt").descending());
        return apiResponseUtil.getResponse(userService.getUsers(approvalStatus, pageable, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Get a user")
    @Permission(name = "Get User By Id", code = "GET_USER_BY_ID")
    @GetMapping("/{id}")
    public ResponseEntity<?> getUser(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(userService.getUser(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Delete a user", description = "Soft delete; ends the user's sessions")
    @Permission(name = "Delete User", code = "DELETE_USER")
    @DeleteMapping("/{userId}")
    public ResponseEntity<?> deleteUser(@PathVariable UUID userId, Authentication authentication) {
        return apiResponseUtil.getResponse(userService.deleteUser(userId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Change my password", description = "Requires the current password; signs out all other sessions")
    @Permission(name = "Change password", code = "CHANGE_PASSWORD", exempted = true)
    @PostMapping("/change-password")
    public ResponseEntity<?> changePassword(@RequestBody PasswordChangeDto passwordChange, Authentication authentication) {
        authenticationService.doChangePassword(passwordChange, ctx(authentication).userId());
        return apiResponseUtil.getResponse(null, null, "Password changed successful", ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }

    private static String comment(DecisionDto decision) {
        return decision == null ? null : decision.getComment();
    }
}
