package tz.com.microfinace.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import tz.com.microfinace.product.entities.ProductCategory;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A new product with its first draft version (BP-05 step 1). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ProductRequest {
    @NotBlank
    @Size(max = 30)
    @Pattern(regexp = "[A-Za-z0-9_-]+", message = "Letters, digits, - and _")
    private String code;
    @NotBlank
    @Size(max = 150)
    private String name;
    @Size(max = 1000)
    private String description;
    /** Also sets the family (loan or savings). */
    @NotNull
    private ProductCategory category;
    /** Terms of version 1. */
    @NotNull
    @Valid
    private VersionRequest terms;
}
