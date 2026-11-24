package tz.com.microfinace.customer.dto;

import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.entities.IdType;
import tz.com.microfinace.customer.entities.OnboardingChannel;

import java.time.LocalDate;
import java.util.UUID;

/**
 * The unmasked identity data the KYC module needs for checks and screening. For system use only: never return it
 * from an API (staff see personal data through GET /api/customers/{id}/pii, which is logged).
 */
public record CustomerKycView(UUID id, UUID tenantId, String customerNo, CustomerType type, CustomerStatus status,
                              String displayName, String firstName, String middleName, String lastName, String businessName,
                              LocalDate dateOfBirth, IdType idType, String idNumber, String phone, OnboardingChannel createdChannel,
                              UUID createdBy, java.util.Set<UUID> jointHolderIds) {
}
