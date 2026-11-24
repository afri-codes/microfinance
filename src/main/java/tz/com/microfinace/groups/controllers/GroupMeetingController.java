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

/** Running a group meeting (BP-32): record, submit with the waterfall, chairperson confirmation, posting. */
@Tag(name = "Group Meeting Controller", description = "Attendance, collections, minutes, chairperson confirmation, handover and posting")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/group-meetings")
public class GroupMeetingController {
    private final MeetingService meetingService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record ConfirmRequest(String code, UUID signedMinutesFileId) {
    }

    public record PostRequest(tz.com.microfinace.loans.entities.Channel channel, String reference) {
    }

    @Operation(summary = "A meeting")
    @Permission(name = "View Group Meeting", code = "VIEW_GROUP_MEETING")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(meetingService.get(id, ctx(a)));
    }

    @Operation(summary = "Record attendance and collections", description = "Per member: present, late, repaid, co-member cover, savings, funds, fines; VSLA shares and loans")
    @Permission(name = "Record Group Meeting", code = "RECORD_GROUP_MEETING")
    @PutMapping("/{id}")
    public ResponseEntity<?> record(@PathVariable UUID id, @RequestBody MeetingService.RecordRequest request, Authentication a) {
        return ok(meetingService.record(id, request, ctx(a)));
    }

    @Operation(summary = "Submit the meeting", description = "Applies fines and the repayment waterfall; computes the handover")
    @Permission(name = "Submit Group Meeting", code = "SUBMIT_GROUP_MEETING")
    @PostMapping("/{id}/submit")
    public ResponseEntity<?> submit(@PathVariable UUID id, Authentication a) {
        return ok(meetingService.submit(id, ctx(a)));
    }

    @Operation(summary = "Send the chairperson the confirmation code", description = "With the attendance and totals")
    @Permission(name = "Send Meeting Confirmation Code", code = "SEND_MEETING_CONFIRMATION_CODE")
    @PostMapping("/{id}/confirmation-code")
    public ResponseEntity<?> sendCode(@PathVariable UUID id, Authentication a) {
        return ok(meetingService.sendConfirmCode(id, ctx(a)));
    }

    @Operation(summary = "Chairperson confirms", description = "By the code, or the signed minutes uploaded")
    @Permission(name = "Confirm Group Meeting", code = "CONFIRM_GROUP_MEETING")
    @PostMapping("/{id}/confirm")
    public ResponseEntity<?> confirm(@PathVariable UUID id, @RequestBody ConfirmRequest request, Authentication a) {
        return ok(meetingService.confirm(id, request.code(), request.signedMinutesFileId(), ctx(a)));
    }

    @Operation(summary = "Receive the handover and post", description = "By someone other than the officer; CASH goes through the receiver's till")
    @Permission(name = "Post Group Meeting", code = "POST_GROUP_MEETING")
    @PostMapping("/{id}/post")
    public ResponseEntity<?> post(@PathVariable UUID id, @RequestBody(required = false) PostRequest request, Authentication a) {
        return ok(meetingService.post(id, request == null ? null : request.channel(), request == null ? null : request.reference(), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
