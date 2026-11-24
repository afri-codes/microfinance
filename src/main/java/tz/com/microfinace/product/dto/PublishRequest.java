package tz.com.microfinace.product.dto;

import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Checker's decision to publish (BP-05 step 11). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class PublishRequest {
    /** First day the version is sold; today or later, default today. */
    private LocalDate effectiveFrom;
    @Size(max = 1000)
    private String comment;
}
