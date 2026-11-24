package tz.com.microfinace.customer.entities;

import tz.com.microfinace.keySecrets.services.Sealing;
import tz.com.microfinace.keySecrets.services.PersonalDataHolder;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * A customer change waiting for a second person (createdBy is the maker): identity data of an active customer,
 * a status change, or a merge of a duplicate into a surviving record.
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "customer_change_requests", indexes = {
        @Index(name = "idx_customer_change_requests_tenant_status", columnList = "tenant_id, status"),
        @Index(name = "idx_customer_change_requests_customer", columnList = "customer_id")})
public class CustomerChangeRequest extends BaseEntity<UUID> implements PersonalDataHolder {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(name = "change_type", nullable = false)
    private ChangeRequestType changeType;
    @Column(nullable = false, length = 500)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChangeRequestStatus status;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_comment", length = 500)
    private String decisionComment;

    // STATUS_CHANGE
    @Enumerated(EnumType.STRING)
    @Column(name = "requested_status")
    private CustomerStatus requestedStatus;
    @Column(name = "status_expires_at")
    private LocalDate statusExpiresAt;

    // MERGE: customerId is the duplicate that will be closed into the survivor
    @Column(name = "survivor_id")
    private UUID survivorId;

    // SENSITIVE_UPDATE: the new values (null = unchanged)
    @Column(name = "new_first_name", length = 100)
    private String newFirstName;
    @Column(name = "new_middle_name", length = 100)
    private String newMiddleName;
    @Column(name = "new_last_name", length = 100)
    private String newLastName;
    @Column(name = "new_business_name", length = 200)
    private String newBusinessName;
    @Column(name = "new_date_of_birth")
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private LocalDate legacyNewDateOfBirth;
    @Column(name = "new_date_of_birth_enc", length = 200)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String newDateOfBirthEnc;
    @Enumerated(EnumType.STRING)
    @Column(name = "new_id_type")
    private IdType newIdType;
    @Column(name = "new_id_number", length = 60)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyNewIdNumber;
    @Column(name = "new_id_number_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String newIdNumberEnc;
    @Column(name = "new_phone", length = 20)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyNewPhone;
    @Column(name = "new_phone_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String newPhoneEnc;

    public void decide(UUID checker, boolean approve, String comment, LocalDateTime now) {
        if (status != ChangeRequestStatus.PENDING_APPROVAL) {
            throw new AfriException("This request was already " + status, ResponseEnum.VALIDATION_ERROR);
        }
        if (checker == null) {
            throw new AfriException("Approver could not be identified", ResponseEnum.AUTH_ERROR);
        }
        if (Objects.equals(getCreatedBy(), checker)) {
            throw new AfriException("You cannot approve a change you made", ResponseEnum.FORBIDDEN);
        }
        status = approve ? ChangeRequestStatus.APPROVED : ChangeRequestStatus.REJECTED;
        decidedBy = checker;
        decidedAt = now;
        decisionComment = comment;
    }

    // ---------------------------------------------------------------- encrypted personal data (BP-52)

    public String getNewIdNumber() {
        return newIdNumberEnc != null ? Sealing.open("customer.change.newIdNumber", newIdNumberEnc) : legacyNewIdNumber;
    }

    public void setNewIdNumber(String value) {
        newIdNumberEnc = Sealing.seal(tenantId, "customer.change.newIdNumber", value);
        legacyNewIdNumber = newIdNumberEnc == null ? value : null;
    }

    public String getNewPhone() {
        return newPhoneEnc != null ? Sealing.open("customer.change.newPhone", newPhoneEnc) : legacyNewPhone;
    }

    public void setNewPhone(String value) {
        newPhoneEnc = Sealing.seal(tenantId, "customer.change.newPhone", value);
        legacyNewPhone = newPhoneEnc == null ? value : null;
    }

    public LocalDate getNewDateOfBirth() {
        return newDateOfBirthEnc != null ? LocalDate.parse(Sealing.open("customer.change.newDateOfBirth", newDateOfBirthEnc)) : legacyNewDateOfBirth;
    }

    public void setNewDateOfBirth(LocalDate value) {
        newDateOfBirthEnc = Sealing.seal(tenantId, "customer.change.newDateOfBirth", value == null ? null : value.toString());
        legacyNewDateOfBirth = newDateOfBirthEnc == null ? value : null;
    }

    @Override
    public boolean hasPlaintextPersonalData() {
        return legacyNewIdNumber != null || legacyNewPhone != null || legacyNewDateOfBirth != null;
    }

    @Override
    public void encryptPersonalData() {
        setNewIdNumber(getNewIdNumber());
        setNewPhone(getNewPhone());
        setNewDateOfBirth(getNewDateOfBirth());
    }
}
