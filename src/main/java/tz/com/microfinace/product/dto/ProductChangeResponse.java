package tz.com.microfinace.product.dto;

import tz.com.microfinace.product.entities.ProductChange;
import tz.com.microfinace.product.entities.ProductChangeAction;

import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ProductChangeResponse {
    private Integer versionNo;
    private ProductChangeAction action;
    private String before;
    private String after;
    private String comment;
    private UUID changedBy;
    private LocalDateTime changedAt;

    public static ProductChangeResponse from(ProductChange c) {
        return new ProductChangeResponse(c.getVersionNo(), c.getAction(), c.getBefore(), c.getAfter(), c.getComment(),
                c.getCreatedBy(), c.getCreatedAt());
    }
}
