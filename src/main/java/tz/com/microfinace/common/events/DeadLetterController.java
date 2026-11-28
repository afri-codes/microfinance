package tz.com.microfinace.common.events;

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

import java.util.Map;
import java.util.UUID;

/** Failed asynchronous events and their replay (BP-46). */
@Tag(name = "Dead Letter Controller", description = "Events a handler failed on: list, replay after the fix, or discard")
@RestController
@RequestMapping("/api/platform/failed-events")
@RequiredArgsConstructor
public class DeadLetterController {
    private final DeadLetters deadLetters;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Failed events waiting")
    @Permission(name = "View Failed Events", code = "VIEW_FAILED_EVENTS")
    @GetMapping
    public ResponseEntity<?> open(Authentication a) {
        AuthContext.of(a, authDetailsExtractor);
        return apiResponseUtil.getResponse(deadLetters.open(), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Replay a failed event", description = "Calls its handler again with the stored event")
    @Permission(name = "Replay Failed Event", code = "REPLAY_FAILED_EVENT")
    @PostMapping("/{id}/replay")
    public ResponseEntity<?> replay(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(deadLetters.replay(id, AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Discard a failed event", description = "With the reason")
    @Permission(name = "Discard Failed Event", code = "DISCARD_FAILED_EVENT")
    @PostMapping("/{id}/discard")
    public ResponseEntity<?> discard(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return apiResponseUtil.getResponse(deadLetters.discard(id, body.get("reason"), AuthContext.of(a, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }
}
