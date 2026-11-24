package tz.com.microfinace.product.dto;

import tz.com.microfinace.product.entities.ProductVersion;
import tz.com.microfinace.product.entities.VersionStatus;

import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class VersionSummary {
    private UUID id;
    private int versionNo;
    private VersionStatus status;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;

    public static VersionSummary from(ProductVersion v) {
        return new VersionSummary(v.getId(), v.getVersionNo(), v.getStatus(), v.getEffectiveFrom(), v.getEffectiveTo());
    }
}
