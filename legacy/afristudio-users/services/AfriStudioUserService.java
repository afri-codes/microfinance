package tz.com.microfinace.auth.users.services;


import afriUtils.enums.UserType;
import afristudio.dto.LoginRequest;
import afristudio.dto.RoleDto;
import afristudio.dto.RolePermissionDto;
import afristudio.dto.UserDto;
import afristudio.rabbittmq.dto.UpdateUserDto;
import afristudio.users.entities.Role;
import afristudio.users.entities.User;

import java.util.List;
import java.util.UUID;

public interface AfriStudioUserService {
    User addUser(UserDto userDto, UUID userId, String userToken);

    List<User> getUsers();

    List<Role> getRoles();

    Role addRole(RoleDto roleDto, UUID createdBy);

    User findUserByUsernameAndType(String userName, UserType type);

    User updateUser(UserDto userDto, UUID userId);

    User lockUnlockUserAccount(String userId, UUID userId1, int i);

    User deleteUserById(UUID userId,UUID updatedBy);

    User getUserById(UUID uuid);

    Role getRoleById(UUID uuid);

    Role deleteRoleById(UUID uuid,UUID updatedBy);

    Role updateRole(RoleDto roleDto, UUID userId);
    void getAllServicesPermission();

    Role updateRoleWithPermission(RolePermissionDto rolePermissionDto, UUID userId);

    User addPublicUser(UserDto userDto);

    void initilizeUserData();


    void updateUserNamesAndProfileId(UpdateUserDto updateUserDto);

    List<User> getByRoleName(String roleName);

    List<User> getUsersByType(String userType);


    void preLoginChecks(LoginRequest loginRequest);
    void recordFailedAttempt(String username , String ip);
    boolean isStrongPassword(String password);

    User findUserByUsername(String email);
}
