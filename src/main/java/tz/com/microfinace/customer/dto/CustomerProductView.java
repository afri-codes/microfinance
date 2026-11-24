package tz.com.microfinace.customer.dto;

import tz.com.microfinace.customer.entities.CustomerSegment;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerType;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/** What savings and loans need to check product eligibility and mandates. For system use only. */
public record CustomerProductView(UUID id, UUID tenantId, String customerNo, String displayName, CustomerType type, CustomerStatus status,
                                  CustomerSegment segment, LocalDate dateOfBirth, UUID branchId, UUID officerId, Set<UUID> jointHolderIds) {

    public boolean isActive() {
        return status == CustomerStatus.ACTIVE;
    }
}
