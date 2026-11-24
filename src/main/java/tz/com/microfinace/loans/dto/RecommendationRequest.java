package tz.com.microfinace.loans.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The credit analyst's view (BP-18 step 8). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class RecommendationRequest {
    @NotNull
    private Boolean recommended;
    @NotBlank
    @Size(max = 2000)
    private String creditMemo;
}
