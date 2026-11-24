package tz.com.microfinace.auth.users.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import afriUtils.responses.ApiResponseUtil;
import afristudio.common.SystemUserTypes;
import afristudio.dto.UserDto;
import afristudio.users.entities.User;
import afristudio.users.services.AfriStudioUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.stream.Collectors;



@RestController
@RequestMapping("/public")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "User Controller", description = "Handles user management actions")
public class PublicController {
    private final AfriStudioUserService afriStudioUserService;
    private final AuthDetailsExtractor authDetailsExtractor;
    private final ApiResponseUtil apiResponse;
    private final Validator validator;


    @Operation(summary = "Register a new user no authentication && This endpoint do registration of user. Always creates a CUSTOMER account; userType and roles in the request are ignored")
    @Permission(name = "Register Public User", code = "REGISTER_PUBLIC_USER")
    @PostMapping("/users")
    public ResponseEntity<?> register(@RequestBody UserDto userDto) {
        // Set the type before validating: UserDto requires userType, but public callers need not send it
        userDto.setUserType(SystemUserTypes.CUSTOMER);
        var violations = validator.validate(userDto);
        if (!violations.isEmpty()) {
            throw new AfriException(violations.stream().map(ConstraintViolation::getMessage).sorted()
                    .collect(Collectors.joining(", ")), ResponseEnum.VALIDATION_ERROR);
        }
        User user = afriStudioUserService.addPublicUser(userDto);
        return apiResponse.getResponse(user, ResponseEnum.SUCCESS);
    }


}
