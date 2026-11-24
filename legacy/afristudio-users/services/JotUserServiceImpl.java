package tz.com.microfinace.auth.users.services;

import afriSecurity.permissions.entities.PermissionEndpoint;
import afriSecurity.permissions.services.PermissionService;
import afriUtils.dto.SmsBody;
import afriUtils.dto.TemplatedEmail;
import afriUtils.enums.EmailType;
import afriUtils.enums.ResponseEnum;
import afriUtils.enums.UserType;
import afriUtils.responses.AfriException;
import afriUtils.tools.TokenGenerator;
import afristudio.auth.services.RefreshTokenService;
import afristudio.common.SystemUserTypes;
import afristudio.dto.*;
import afristudio.rabbittmq.dto.UpdateUserDto;
import afristudio.users.entities.LoginAttempt;
import afristudio.users.entities.Permission;
import afristudio.users.entities.Role;
import afristudio.users.entities.User;
import afristudio.users.repositories.LoginAttemptRepository;
import afristudio.users.repositories.PermissionRepository;
import afristudio.users.repositories.RoleRepository;
import afristudio.users.repositories.UserRepository;
import io.micrometer.common.util.StringUtils;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static afristudio.seeders.DataSeeder.MASTER_ROLE;


@Service
@Slf4j
@RequiredArgsConstructor
public class JotUserServiceImpl implements AfriStudioUserService {
    @Value("${uaa.account.login.url}")
    private String loginPageUrl;
    @Value("${afri.trans.queues.templated.email}")
    private String TEMPLATED_EMAIL_QUEUE;

    @Value("${afri.trans.queues.smsout.name}")
    private String SMS_OUT_QUEUE;

    @Value("${uaa.account.activation.url}")
    private String accountActivationUrl;

    @Value("${uaa.logingmaxattempts:5}")
    private Integer MAX_ATTEMPTS;

    private static final int BATCH_SIZE = 100;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder encoder;
    private final PermissionService secLibPermissionService;
    private final RolePermissionService rolePermissionService;
    private final PermissionRepository permissionRepository;
    private final AsycUtil asycUtil;
    private final EntityManager entityManager;
    private final RabbitTemplate rabbitTemplate;
    private final LoginAttemptRepository loginAttemptRepository;
    private final RefreshTokenService refreshTokenService;


    @Override
    @Transactional
    public User addUser(UserDto userDto, UUID userId, String token) {
        if (userDto.getUserType() == null) {
            throw new AfriException("User type must be provided");
        }
        if (!SystemUserTypes.isAssignable(userDto.getUserType())) {
            throw new AfriException("User type must be one of " + SystemUserTypes.ASSIGNABLE, ResponseEnum.VALIDATION_ERROR);
        }
        if (SystemUserTypes.STAFF.contains(userDto.getUserType())) {
            requireSuperAdmin(userId, "create " + userDto.getUserType() + " accounts");
        }

        userRepository.findByEmailAndType(userDto.getEmail(), userDto.getUserType())
                .ifPresent(u -> { throw new AfriException("User account already exists"); });


        User user = new User();
        BeanUtils.copyProperties(userDto, user);
        user.setType(userDto.getUserType());
        user.setCreatedBy(userId == null? user.getId():userId);
        user.setActivationToken(UUID.randomUUID().toString());
        user.setName(userDto.getFirstName() + " " + userDto.getLastName());
        generateActivationCode(user);


        if (userDto.getRoles() == null || userDto.getRoles().isEmpty()) {
            Optional<Role> role = roleRepository.findByTypeAndRoleName(99, userDto.getUserType().name());
            role.ifPresent(value -> user.setRoles(List.of(value)));
        } else {
            List<UUID> roleUuIds = userDto.getRoles().stream().map(UUID::fromString).toList();
            List<Role> roles = roleRepository.findAllById(roleUuIds);
            user.setRoles(roles);

        }
        String password = switch (userDto.getUserType()) {
            case SUPER_ADMIN -> {
                if (token == null || token.isEmpty()) {
                    throw new AfriException("An error occurred while attempting to register a new user with user type [SUPER_ADMIN]");
                }
                user.setStatus(1); // auto activate
                yield generateUserPass();
            }
            case ADMIN, CUSTOMER -> {
                String providedPassword = userDto.getPassword();
                if (providedPassword == null || providedPassword.isBlank()) {
                    throw new AfriException("Password must not be blank.");
                }
                if (!isStrongPassword(providedPassword)) {
                    throw new AfriException("Password does not meet strength requirements.");
                }
                yield providedPassword;
            }
            default -> throw new AfriException("User type must be one of " + SystemUserTypes.ASSIGNABLE, ResponseEnum.VALIDATION_ERROR);
        };

        log.info("Adding user applicant: {}", user);
        user.setPassword(encoder.encode(password));
        user.setLastPassChangeAt(LocalDateTime.now()); // To track password expire date

        TemplatedEmail templatedEmail = getTemplatedEmail(user,password);

        SmsBody smsBody = getSmsBody(user);

        rabbitTemplate.convertAndSend(TEMPLATED_EMAIL_QUEUE,templatedEmail);
        rabbitTemplate.convertAndSend(SMS_OUT_QUEUE,smsBody);

        log.info("{} Email published to queue",templatedEmail.getTo());
        log.info("{} Email published to queue",smsBody.getMessage());


        return userRepository.save(user);
    }



    private void generateActivationCode(User user) {
        SecureRandom random = new SecureRandom();
        String code = String.format("%06d", random.nextInt(1_000_000));
        user.setActivationCode(code);
        user.setActivationCodeExpiry(LocalDateTime.now().plusMinutes(5));
        user.setActivationAttempts(0);
        user.setActivationLocked(false);
    }

    public boolean isStrongPassword(String password) {
        if (password == null) return false;

        return password.length() >= 8 &&
                password.matches(".*[A-Z].*") &&       // At least one uppercase letter
                password.matches(".*[a-z].*") &&       // At least one lowercase letter
                password.matches(".*\\d.*") &&         // At least one digit
                password.matches(".*[@#$%^&+=!].*");   // At least one special character
    }

    @Override
    public User findUserByUsername(String email) {
        Optional<User> user = userRepository.findByEmail(email);
        if(user.isPresent()){
            return user.get();
        }
        return null;
    }


    private TemplatedEmail getTemplatedEmail(User user,String password) {
        TemplatedEmail templatedEmail = new TemplatedEmail();
        if(!user.getType().equals(UserType.SUPER_ADMIN)){
            templatedEmail.setEmailType(EmailType.ACCOUNT_ACTIVATION);
        }else{
            templatedEmail.setEmailType(EmailType.ACCOUNT_REGISTRATION);
        }
        templatedEmail.setTo(user.getEmail());
        templatedEmail.setSubject("Account Activation");
        Map<String, Object> props = new HashMap<>();
        // The notification service inserts values into HTML unescaped, so escape the user-supplied name
        props.put("name", HtmlUtils.htmlEscape(String.valueOf(user.getName())));
        props.put("username", user.getEmail());
        props.put("activationLink", accountActivationUrl+"?token="+user.getActivationToken());
        props.put("activationToken", user.getActivationToken());
        props.put("activationCode", user.getActivationCode());
        // Only a super admin's password is system-generated and must be emailed; everyone else chose
        // their own, and the message (including properties) is logged by the notification service
        if (user.getType() == UserType.SUPER_ADMIN) {
            props.put("password", password);
        }
        props.put("loginPage", loginPageUrl);
        templatedEmail.setProperties(props);
        return templatedEmail;
    }


    private SmsBody getSmsBody(User user) {

        SmsBody smsBody = new SmsBody();

        // Compose the SMS message
        String message = String.format(
                "Hello %s, your account has been created. " + "Username: %s. " + "Your activation code is: %s",
                user.getName(),
                user.getEmail(),
                user.getActivationCode()
        );

        smsBody.setMessage(message);
        smsBody.setSenderMobileNumber(Collections.singletonList(user.getMobileNumber())); // assuming getPhoneNumber() exists
        return smsBody;
    }

    private String generateUserPass() {
        return TokenGenerator.generatePassword();
    }

    @Override
    public List<User> getUsers() {
        return userRepository.findAll();
    }

    @Override
    public List<Role> getRoles() {
        return roleRepository.findAll();
    }

    @Override
    public Role addRole(RoleDto roleDto, UUID createdBy) {
        Role role = new Role();
        role.setRoleName(roleDto.getName());
        role.setDescription(roleDto.getDescription());
        role.setCreatedBy(createdBy);
        return roleRepository.save(role);
    }

    @Override
    public User findUserByUsernameAndType(String userName,UserType type) {
        Optional<User> userOptional = userRepository.findByEmailAndType(userName,type);
        if (userOptional.isPresent()) {
            log.info("user found");
            return userOptional.get();
        }
        log.info("user  not found");
        return null;
    }



    @Override
    @Transactional
    public User updateUser(UserDto userDto, UUID userId) {
        String dtoUserId = userDto.getUserId();
        if (dtoUserId == null)
            throw new AfriException("Can not update user, please provide UserId");
        Optional<User> opUser = userRepository.findById(UUID.fromString(dtoUserId));
        if (opUser.isEmpty())
            throw new AfriException("Could not find  user with given information for update", ResponseEnum.NO_RECORD);
        User user = opUser.get();

        UserType newType = userDto.getUserType() == null ? user.getType() : userDto.getUserType();
        if (!SystemUserTypes.isAssignable(newType)) {
            throw new AfriException("User type must be one of " + SystemUserTypes.ASSIGNABLE, ResponseEnum.VALIDATION_ERROR);
        }
        if (SystemUserTypes.STAFF.contains(newType) || SystemUserTypes.STAFF.contains(user.getType())) {
            requireSuperAdmin(userId, "manage staff accounts");
        }
        boolean typeChanged = newType != user.getType();
        if (typeChanged && user.getId().equals(userId)) {
            // Prevents a super admin from demoting themselves and leaving nobody able to manage staff
            throw new AfriException("You cannot change the type of your own account", ResponseEnum.FORBIDDEN);
        }

        // Only overwrite what was sent, so a partial form does not blank out other fields
        if (StringUtils.isNotBlank(userDto.getEmail())) {
            String email = userDto.getEmail().trim().toLowerCase();
            if (!email.equalsIgnoreCase(user.getEmail()) && userRepository.existsByEmailIgnoreCaseAndIdNot(email, user.getId())) {
                throw new AfriException("Another account already uses this email", ResponseEnum.VALIDATION_ERROR);
            }
            user.setEmail(email);
        }
        if (StringUtils.isNotBlank(userDto.getMobileNumber())) user.setMobileNumber(userDto.getMobileNumber().trim());
        if (StringUtils.isNotBlank(userDto.getFirstName())) user.setFirstName(userDto.getFirstName().trim());
        if (StringUtils.isNotBlank(userDto.getLastName())) user.setLastName(userDto.getLastName().trim());
        if (userDto.getMiddleName() != null) {
            user.setMiddleName(StringUtils.isBlank(userDto.getMiddleName()) ? null : userDto.getMiddleName().trim());
        }
        user.setName(user.getFirstName() + " " + user.getLastName());
        user.setType(newType);

        // Customers always carry just the customer role; staff get the requested roles, or keep
        // their current ones (falling back to the type's default role when the type changed)
        if (newType == SystemUserTypes.CUSTOMER) {
            user.setRoles(defaultRoles(newType));
        } else if (userDto.getRoles() != null && !userDto.getRoles().isEmpty()) {
            List<UUID> roleIds = userDto.getRoles().stream().map(UUID::fromString).distinct().toList();
            List<Role> roles = roleRepository.findAllById(roleIds);
            if (roles.size() != roleIds.size()) {
                throw new AfriException("One or more roles could not be found", ResponseEnum.VALIDATION_ERROR);
            }
            user.setRoles(new ArrayList<>(roles));
        } else if (typeChanged) {
            user.setRoles(defaultRoles(newType));
        }

        user.setUpdatedBy(userId);
        return userRepository.save(user);
    }

    private List<Role> defaultRoles(UserType type) {
        return roleRepository.findByTypeAndRoleName(99, type.name())
                .map(role -> new ArrayList<>(List.of(role)))
                .orElseGet(ArrayList::new);
    }

    @Override
    public User lockUnlockUserAccount(String userId, UUID updatedBy, int action) {
        Optional<User> opUser = userRepository.findById(UUID.fromString(userId));
        if (opUser.isEmpty())
            throw new AfriException("Could not find  user with given information to " + (action == 1 ? "lock" : "unlock"), ResponseEnum.NO_RECORD);
        User user = opUser.get();
        user.setUpdatedBy(updatedBy);
        user.setIsLocked(action == 1);
        if (action == 1) refreshTokenService.revokeAllForUser(user.getId(), "ACCOUNT_LOCKED");
        return userRepository.save(user);
    }

    @Override
    public User deleteUserById(UUID userId, UUID updatedBy) {
        Optional<User> optionalUser = userRepository.findById(userId);
        if (optionalUser.isEmpty())
            throw new AfriException("Could not find  user with given information to delete", ResponseEnum.NOT_FOUND);
        User user = optionalUser.get();
        user.setUpdatedBy(updatedBy);
        user.setDeletedAt(LocalDateTime.now());
        refreshTokenService.revokeAllForUser(user.getId(), "ACCOUNT_DELETED");
        return userRepository.save(user);
    }

    @Override
    public User getUserById(UUID userId) {
        Optional<User> optionalUser = userRepository.findById(userId);
        if (optionalUser.isEmpty())
            throw new AfriException("Could not find  user with given information", ResponseEnum.NO_RECORD);
        return optionalUser.get();
    }

    @Override
    public Role getRoleById(UUID roleId) {
        Optional<Role> optionalRole = roleRepository.findById(roleId);
        if (optionalRole.isEmpty())
            throw new AfriException("Could not find  role with given information", ResponseEnum.NO_RECORD);
        return optionalRole.get();
    }

    @Override
    public Role deleteRoleById(UUID roleId, UUID updatedBy) {
        Optional<Role> optionalRole = roleRepository.findById(roleId);
        if (optionalRole.isEmpty())
            throw new AfriException("Could not find  role with given information", ResponseEnum.NO_RECORD);
        Role role = optionalRole.get();
        log.info("deleting role {}", role.getId());
        if (!userRepository.findUserByRoles(role).isEmpty())
            throw new AfriException("You cannot delete this role because it has users assigned.", ResponseEnum.FORBIDDEN);
        role.setUpdatedBy(updatedBy);
        role.setDeletedAt(LocalDateTime.now());
        return roleRepository.save(role);
    }

    @Override
    public Role updateRole(RoleDto roleDto, UUID updatedBy) {
        if (roleDto.getRoleId() == null)
            throw new AfriException("Role Id must be given");
        Optional<Role> optionalRole = roleRepository.findById(UUID.fromString(roleDto.getRoleId()));
        if (optionalRole.isEmpty())
            throw new AfriException("Could not find  role with given information", ResponseEnum.NO_RECORD);
        Role role = optionalRole.get();
        role.setUpdatedBy(updatedBy);
        role.setRoleName(roleDto.getName());
        role.setDescription(roleDto.getDescription());
        return roleRepository.save(role);
    }

    @Override
    public void getAllServicesPermission() {
//        List<PermissionEndpoint> notificationPermissions = getNotificationPermissions();
        List<PermissionEndpoint> uaaPermissions = getUaaPermissions();
//        List<PermissionEndpoint> filePermissions = getFilePermissions();
//        List<PermissionEndpoint> afriTransPermissions = getAfriTransPermissions();

        log.info("GOT uaa permissions {}", uaaPermissions.size());
//        log.info("GOT recruitment permissions {}", afriTransPermissions.size());
        List<EndpointPermissionHolder> endpointPermissionHolders = new ArrayList<>();
//        endpointPermissionHolders.add(new EndpointPermissionHolder("notifications", notificationPermissions));
//        endpointPermissionHolders.add(new EndpointPermissionHolder("file", filePermissions));
        endpointPermissionHolders.add(new EndpointPermissionHolder("uaa", uaaPermissions));
//        endpointPermissionHolders.add(new EndpointPermissionHolder("afritrans", afriTransPermissions));
        saveUpdatePermissions(endpointPermissionHolders);

    }


//    private List<PermissionEndpoint> getNotificationPermissions() {
//        try {
//            return notificationFeignClient.getPermissions();
//        } catch (Exception exception) {
//            log.error("Error while communicating with Notification service ofr authentication", exception);
//        }
//        return new ArrayList<>();
//    }

    private List<PermissionEndpoint> getUaaPermissions() {
        try {
            return secLibPermissionService.getAllPermissions();
        } catch (Exception exception) {
            log.error("Error while communicating with Notification service ofr authentication", exception);
        }
        return new ArrayList<>();
    }








    //    @Transactional
    public void saveUpdatePermissions(List<EndpointPermissionHolder> endpointPermissionHolders) {
        List<Permission> permissions = new ArrayList<>();
        List<Permission> allPermissions = permissionRepository.findAll();
        for (EndpointPermissionHolder ph : endpointPermissionHolders) {
            log.info("Working on {} permissions", ph.getServiceName());
            for (PermissionEndpoint p : ph.getPermissions()) {
                // check if permission code exists
                List<Permission> existPermissions = allPermissions.stream().filter(pm -> pm.getCode().equals(p.getCode()))
                        .toList();
                if (existPermissions.isEmpty()) {
                    permissions.add(Permission.builder()
                            .code(p.getCode())
                            .id(p.getId())
                            .name(p.getName())
                            .description(p.getDescription())
                            .serviceName(p.getServiceName())
                            .build());
                }

            }
        }
        log.info("Total permissions to save {}", permissions.size());
        if (!permissions.isEmpty())
            savePermissions(permissions);
        // update master role permissions
        Optional<Role> r = roleRepository.findByTypeAndRoleName(99, MASTER_ROLE);
        if (r.isPresent()) {
            Role role = r.get();
            List<String> rolPerms = role.getPermissions().stream().map(Permission::getCode).toList();
            List<String> allPerms = allPermissions.stream().map(Permission::getCode).toList();
            if (!new HashSet<>(rolPerms).containsAll(allPerms)) {
                role.setPermissions(new LinkedHashSet<>(rolePermissionService.getPermissions()));
                roleRepository.save(role);
            } else {
                log.info("All permissions exists no action taken");
            }

        }

    }


    @Override
    public Role updateRoleWithPermission(RolePermissionDto dto, UUID userId) {
        var role = roleRepository.findById(UUID.fromString(dto.getRoleId()));
        if (role.isEmpty()) {
            throw new AfriException("Could not find role submitted in this request", ResponseEnum.NOT_FOUND);
        }
        List<UUID> permissionIds = dto.getPermissionIds().stream()
                .map(UUID::fromString)
                .toList();

        var permissions = permissionRepository.findAllById(permissionIds);
        Role role1 = role.get();
        role1.setPermissions(new HashSet<>(permissions));
        return roleRepository.save(role1);
    }

    @Override
    public User addPublicUser(UserDto userDto) {
        // Public sign-up always creates a customer: any user type or roles sent are ignored, so the
        // account gets exactly the customer default role
        userDto.setUserType(SystemUserTypes.CUSTOMER);
        userDto.setRoles(null);
        return addUser(userDto,null,null);
    }


    private void savePermissions(List<Permission> permissions) {
        for (Permission p : permissions) {
            try {
                permissionRepository.save(p);
            } catch (Exception ex) {

            }
        }
    }

    @Override
    public void initilizeUserData() {
        checkAndSaveDefaultRoles();
        Role masterRole = null;
        Optional<Role> roleOpt = roleRepository.findByTypeAndRoleName(99,MASTER_ROLE);
        if(roleOpt.isEmpty()){
            log.debug("Master role not created, creating");
            Role role  = new Role();
            role.setRoleName("MASTER ROLE");
            role.setType(99);
            roleAssignAllPermissions(role);
            masterRole = roleRepository.save(role);
        }else{
            masterRole = roleOpt.get();
            roleAssignAllPermissions(masterRole);
            masterRole = roleRepository.save(masterRole);
        }

        Optional<User> masterUserOpt = userRepository.findByEmailAndType("admin@afristudio.go.tz",UserType.SUPER_ADMIN);

        if(masterUserOpt.isEmpty()){
            User user = User.builder()
                    .name("Admin User")
                    .email("admin@afristudio.go.tz")
                    .password(encoder.encode("123456789"))
                    .type(UserType.SUPER_ADMIN)
                    .roles(List.of(masterRole))
                    .lastPassChangeAt(LocalDateTime.now())
                    .build();
            userRepository.save(user);
        }else{
            var role =  masterUserOpt.get().getRoles();
            if(role.isEmpty()){
                User user = masterUserOpt.get();
                List<Role> roles = new ArrayList<>();
                roles.add(masterRole);
                user.setRoles(roles);
                userRepository.save(user);
            }
        }
    }

    private void roleAssignAllPermissions(Role role) {
        role.setPermissions(new HashSet<>(getPermissions(List.of(
                "jsc-uaa","master-data-service",
                "jsc-notification-service",
                "jsc-file-service","jsc-complaints",
                "jot-employee-registry"))));
    }

    private void checkAndSaveDefaultRoles(){
        List<String> defaultRoleNames = SystemUserTypes.ASSIGNABLE.stream().map(Enum::name).toList();
        log.debug("DEFAULT ROLES FOUND {}",defaultRoleNames);
        List<Role> roles = roleRepository.findDefaultRoles(99,defaultRoleNames);

        if(roles.isEmpty()){
            for(String roleName : defaultRoleNames){
                roles.add(Role.builder()
                        .roleName(roleName)
                        .type(99)
                        .status(1)
                        .description(getRoleDescription(roleName))
                        .build());
            }
            roleRepository.saveAll(roles);
        }
        else{
            List<String> existingRoleNames = roles.stream()
                    .map(Role::getRoleName)
                    .toList();
            List<String> missingRoleNames = defaultRoleNames.stream()
                    .filter(roleName -> !existingRoleNames.contains(roleName))
                    .toList();
            if(!missingRoleNames.isEmpty()){
                for(String roleName : missingRoleNames){
                    roles.add(Role.builder()
                            .roleName(roleName)
                            .type(99)
                            .status(1)
                            .description(getRoleDescription(roleName))
                            .build());
                }
                roleRepository.saveAll(roles);
            }

        }

    }


    private String getRoleDescription(String name) {
        if (name.equals(SystemUserTypes.SUPER_ADMIN.name())) return "Super administrator: full access, manages staff";
        if (name.equals(SystemUserTypes.ADMIN.name())) return "Administrator: manages artworks, currencies and orders";
        if (name.equals(SystemUserTypes.CUSTOMER.name())) return "Customer: browses artworks and places orders";
        return name;
    }

    // Staff accounts (ADMIN/SUPER_ADMIN) can only be created or changed by a super admin
    private void requireSuperAdmin(UUID actorId, String action) {
        boolean isSuperAdmin = actorId != null && userRepository.findById(actorId)
                .map(actor -> actor.getType() == SystemUserTypes.SUPER_ADMIN)
                .orElse(false);
        if (!isSuperAdmin) {
            throw new AfriException("Only a super admin can " + action, ResponseEnum.FORBIDDEN);
        }
    }


    private List<Permission> getPermissions(List<String> services){
        return permissionRepository.findByServiceNameIn(services);
    }

    @Override
    public void updateUserNamesAndProfileId(UpdateUserDto dto) {
        var user = userRepository.findById(dto.getUserId()).orElseThrow(() -> new AfriException("Could not find user with Id " + dto.getUserId()));
        user.setName(dto.getName());
        user.setProfileId(dto.getProfileId());
        userRepository.save(user);
    }

    @Override
    public List<User> getByRoleName(String roleName){
        Optional<Role> role = roleRepository.findByRoleName(roleName);
        if(role.isEmpty()){
            throw new AfriException("Role not found",ResponseEnum.NOT_FOUND);
        }
        return userRepository.findUserByRoles(role.get());
    }

    @Override
    public List<User> getUsersByType(String userType){
        if (StringUtils.isBlank(userType)) {
            throw new AfriException("User type must be provided", ResponseEnum.VALIDATION_ERROR);
        }
        if (SystemUserTypes.RECOGNISED.stream().noneMatch(t -> t.name().equals(userType))) {
            throw new AfriException("User type must be one of " + SystemUserTypes.RECOGNISED, ResponseEnum.VALIDATION_ERROR);
        }
        return userRepository.findAllByType(UserType.valueOf(userType));
    }


    @Override
    public void preLoginChecks(LoginRequest loginRequest) {
        Optional<LoginAttempt> opt = loginAttemptRepository.findFirstByUserNameOrderByIdDesc(loginRequest.getEmail());
        if (opt.isPresent()) {
            LoginAttempt attempt = opt.get();
            LocalDateTime lockoutUntil = attempt.getLockoutUntil();
            if (lockoutUntil != null && lockoutUntil.isAfter(LocalDateTime.now())) {
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
                String formattedDateTime = lockoutUntil.format(formatter);
                throw new AfriException("Account is temporarily locked until: " + formattedDateTime);
            }
        }
    }

    @Override
    @Transactional
    public void recordFailedAttempt(String username,String ip) {
        LoginAttempt attempt = loginAttemptRepository.findFirstByUserNameOrderByIdDesc(username)
                .orElseGet(() -> LoginAttempt.builder()
                        .userName(username)
                        .attempts(0)
                        .round(0)
                        .build());
        int attempts = attempt.getAttempts() + 1;
        attempt.setAttempts(attempts);
        attempt.setIp(StringUtils.isBlank(attempt.getIp())? ip :attempt.getIp()+","+ip);

        if(attempt.getLockoutUntil() != null && attempt.getLockoutUntil().isBefore(LocalDateTime.now())){
            int lastFailures = attempt.getAttempts();
            int previousRound = Objects.requireNonNullElse(attempt.getRound(),0);
            loginAttemptRepository.deleteByUserName(username);

            attempts = 1;
            attempt = LoginAttempt.builder()
                    .userName(username)
                    .attempts(1)
                    .lockoutUntil(null)
                    .build();
            if(lastFailures >=MAX_ATTEMPTS){
                attempt.setRound(previousRound+1);
            }
        }

        if (attempts >= MAX_ATTEMPTS) {
            int extra = attempt.getRound();
            int lockoutDuration = 5 + (5 * extra);
            attempt.setLockoutUntil(LocalDateTime.now().plusMinutes(lockoutDuration));
        }
        loginAttemptRepository.save(attempt);
    }

    public void resetAttempts(String username) {
        loginAttemptRepository.deleteByUserName(username);
    }
}
