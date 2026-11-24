package tz.com.microfinace.kyc.dto;

import tz.com.microfinace.kyc.entities.ListCategory;
import tz.com.microfinace.kyc.entities.WatchlistEntry;

import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class WatchlistEntryResponse {
    private UUID id;
    /** Null for the platform's global lists. */
    private UUID tenantId;
    private String listName;
    private String listVersion;
    private ListCategory category;
    private String fullName;
    private String idNumber;
    private LocalDate dateOfBirth;
    private String countryCode;
    private String remarks;

    public static WatchlistEntryResponse from(WatchlistEntry w) {
        return new WatchlistEntryResponse(w.getId(), w.getTenantId(), w.getListName(), w.getListVersion(), w.getCategory(),
                w.getFullName(), w.getIdNumber(), w.getDateOfBirth(), w.getCountryCode(), w.getRemarks());
    }
}
