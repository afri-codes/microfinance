package tz.com.microfinace.auth.users.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import afristudio.auth.services.AuthenticationService;
import afristudio.dto.PasswordChangeDto;
import afristudio.dto.UserDto;
import afristudio.users.entities.User;
import afristudio.users.services.AfriStudioUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("api/users")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "User Controller", description = "Handles user management actions")
public class UserController {
    private final AfriStudioUserService afriStudioUserService;
    private final AuthDetailsExtractor authDetailsExtractor;
    private final ApiResponseUtil apiResponse;
    private final AuthenticationService authenticationService;


    @Operation(summary = "Register a new user && This endpoint do registration of user. User type must be SUPER_ADMIN, ADMIN or CUSTOMER; only a super admin can create SUPER_ADMIN/ADMIN")
    @Permission(name = "Register User", code = "REGISTER_USER")
    @PostMapping
    public ResponseEntity<?> register(@RequestBody  @Valid UserDto userDto, Authentication authentication) {
        User user = afriStudioUserService.addUser(userDto,authDetailsExtractor.getUserId(authentication),
                authDetailsExtractor.getToken(authentication));
        return apiResponse.getResponse(user, ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update a new user", description = "User type must be SUPER_ADMIN, ADMIN or CUSTOMER (legacy CLIENT accounts become CUSTOMER when updated); only a super admin can change staff accounts")
    @Permission(name = "Update User Information", code = "UPDATE_USER")
    @PutMapping
    public ResponseEntity<?> updateUser(@RequestBody  @Valid  UserDto userDto,Authentication authentication) {

        User user = afriStudioUserService.updateUser(userDto,authDetailsExtractor.getUserId(authentication));
        return apiResponse.getResponse(user,ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Lock User account", description = "Lock user account so that it can not login")
    @Permission(name = "Lock User Account", code = "LOCK_USER_ACCOUNT")
    @PutMapping("/lock/{userId}")
    public ResponseEntity<?> lockUser(@PathVariable(name = "userId") String userId,Authentication authentication) {
        User user = afriStudioUserService.lockUnlockUserAccount(userId,authDetailsExtractor.getUserId(authentication),1);
        return apiResponse.getResponse(null,null,"Account locked successful",ResponseEnum.SUCCESS);
    }

    @Operation(summary = "UnLock User account", description = "Lock user account so that it can login again")
    @Permission(name = "UnLock User Account", code = "UNLOCK_USER_ACCOUNT")
    @PutMapping("/unlock/{userId}")
    public ResponseEntity<?> unLockUser(@PathVariable(name = "userId") String userId,Authentication authentication) {
        User user = afriStudioUserService.lockUnlockUserAccount(userId,authDetailsExtractor.getUserId(authentication),2);
        return apiResponse.getResponse(null,null,"Account unlocked successful",ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Get user list", description = "returns a list of all registered users")
    @Permission(name = "Get All Users", code = "GET_ALL_USERS")
    @GetMapping
    public ResponseEntity<?> getUsers(Authentication auth) {
        List<User> users = afriStudioUserService.getUsers();
        log.info("NI mimi {} ninaeomba list ya users email yangu ni {} na ID {}",
                authDetailsExtractor.getName(auth),
                authDetailsExtractor.getEmail(auth),
                authDetailsExtractor.getUserId(auth));
        return apiResponse.getResponse(users);
    }

    @Operation(summary = "Get user by Id", description = "Endpoint to get single user by userId")
    @Permission(name = "Get User By Id", code = "GET_USER_BY_ID")
    @GetMapping("/{id}")
    public ResponseEntity<?> getUserById(@PathVariable(name = "id") String userId) {
        User users = afriStudioUserService.getUserById(UUID.fromString(userId));

        return apiResponse.getResponse(users);
    }


    @Operation(summary = "Delete user", description = "This endpoint deletes user from the system")
    @Permission(name = "Delete User", code = "DELETE_USER")
    @DeleteMapping("/{userId}")
    public ResponseEntity<?> deleteUser(@PathVariable(name = "userId") String userId,Authentication authentication) {
        User user = afriStudioUserService.deleteUserById(UUID.fromString(userId),authDetailsExtractor.getUserId(authentication));
        return apiResponse.getResponse(null,user,"User deleted successful",ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Manages user passwords", description = "Provides password change functionality.")
    @PostMapping("/change-password")
    @Permission(name = "Change password",exempted = true)
    public ResponseEntity<?> changePassword(@RequestBody  @Valid PasswordChangeDto passwordChange, Authentication authentication) {
        authenticationService.doChangePassword(passwordChange,authDetailsExtractor.getUserId(authentication));
        return apiResponse.getResponse(null,null,"Password changed successful", ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Get user by role name", description = "Endpoint to get users by role name")
    @Permission(name = "Get Users By Role Name", code = "GET_USERS_BY_ROLE_NAME")
    @GetMapping("/{roleName}")
    public ResponseEntity<?> getUsersByRoleName(@PathVariable(name = "roleName") String roleName) {
        List<User> users = afriStudioUserService.getByRoleName(roleName);
        return apiResponse.getResponse(users);
    }

    @Operation(summary = "Get users by user type", description = "Endpoint to get list of users by user type")
    @Permission(name = "Get Users By Type", code = "GET_USERS_BY_TYPE")
    @GetMapping("/type/{userType}")
    public ResponseEntity<?> getUsersByType(@PathVariable(name = "userType") String userType) {
        List<User> users = afriStudioUserService.getUsersByType(userType);
        return apiResponse.getResponse(users);
    }




}
