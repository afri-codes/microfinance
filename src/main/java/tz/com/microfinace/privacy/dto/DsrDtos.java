package tz.com.microfinace.privacy.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.privacy.entities.ConsentChannel;
import tz.com.microfinace.privacy.entities.DataSubjectRequest;
import tz.com.microfinace.privacy.entities.DsrStatus;
import tz.com.microfinace.privacy.entities.DsrType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Data subject requests (BP-49). */
public final class DsrDtos {
    private DsrDtos() {
    }

    public record CreateRequest(@NotNull UUID customerId, @NotNull DsrType type, @NotNull ConsentChannel channel, @Size(max = 1000) String details) {
    }

    /** @param method how identity was confirmed, e.g. "OTP to phone on file + national ID seen" */
    public record VerifyRequest(@NotBlank @Size(max = 100) String method) {
    }

    /** @param note what was done (required for corrections and decision reviews) */
    public record FulfilRequest(@Size(max = 1000) String note) {
    }

    public record RejectRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    public record DsrView(UUID id, String requestNo, UUID customerId, DsrType type, DsrStatus status, ConsentChannel channel, String details,
                          LocalDate dueDate, boolean overdue, UUID verifiedBy, LocalDateTime verifiedAt, String verificationMethod, String outcome,
                          String exportSha256, UUID completedBy, LocalDateTime completedAt, UUID loggedBy, LocalDateTime loggedAt) {
        public static DsrView of(DataSubjectRequest r) {
            boolean open = r.getStatus() == DsrStatus.RECEIVED || r.getStatus() == DsrStatus.VERIFIED;
            return new DsrView(r.getId(), r.getRequestNo(), r.getCustomerId(), r.getType(), r.getStatus(), r.getChannel(), r.getDetails(), r.getDueDate(),
                    open && r.getDueDate().isBefore(LocalDate.now()), r.getVerifiedBy(), r.getVerifiedAt(), r.getVerificationMethod(), r.getOutcome(),
                    r.getExportSha256(), r.getCompletedBy(), r.getCompletedAt(), r.getCreatedBy(), r.getCreatedAt());
        }
    }

    /** The fulfilment; for access and portability it carries the data package once. */
    public record Fulfilment(DsrView request, Map<String, Object> export, Map<String, Integer> erased, List<String> consentsWithdrawn) {
    }
}
