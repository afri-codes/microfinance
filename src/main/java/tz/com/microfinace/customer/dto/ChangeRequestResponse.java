package tz.com.microfinace.customer.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.customer.entities.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A pending or decided customer change. New identity values are masked like the customer's own. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ChangeRequestResponse {
    private UUID id;
    private UUID customerId;
    private ChangeRequestType changeType;
    private String reason;
    private ChangeRequestStatus status;
    private CustomerStatus requestedStatus;
    private LocalDate statusExpiresAt;
    private UUID survivorId;
    private String newName;
    private LocalDate newDateOfBirth;
    private String newIdNumberMasked;
    private String newPhoneMasked;
    private UUID requestedBy;
    private LocalDateTime requestedAt;
    private UUID decidedBy;
    private LocalDateTime decidedAt;
    private String decisionComment;

    public static ChangeRequestResponse from(CustomerChangeRequest r) {
        String newName = r.getNewBusinessName() != null ? r.getNewBusinessName()
                : String.join(" ", java.util.stream.Stream.of(r.getNewFirstName(), r.getNewMiddleName(), r.getNewLastName())
                .filter(s -> s != null && !s.isBlank()).toList());
        return new ChangeRequestResponse(r.getId(), r.getCustomerId(), r.getChangeType(), r.getReason(), r.getStatus(),
                r.getRequestedStatus(), r.getStatusExpiresAt(), r.getSurvivorId(), newName.isBlank() ? null : newName,
                r.getNewDateOfBirth(), Masking.idNumber(r.getNewIdNumber()), Masking.phone(r.getNewPhone()), r.getCreatedBy(),
                r.getCreatedAt(), r.getDecidedBy(), r.getDecidedAt(), r.getDecisionComment());
    }
}
