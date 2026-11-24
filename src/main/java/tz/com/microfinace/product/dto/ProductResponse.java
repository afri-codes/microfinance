package tz.com.microfinace.product.dto;

import tz.com.microfinace.product.entities.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ProductResponse {
    private UUID id;
    private String code;
    private String name;
    private String description;
    private ProductFamily family;
    private ProductCategory category;
    private ProductStatus status;
    /** The version sold today, if any. */
    private Integer currentVersionNo;
    private List<VersionSummary> versions;
    private LocalDateTime retiredAt;
    private String retireReason;
}
