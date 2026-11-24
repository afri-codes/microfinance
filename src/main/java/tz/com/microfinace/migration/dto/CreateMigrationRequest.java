package tz.com.microfinace.migration.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record CreateMigrationRequest(@NotBlank @Size(max = 150) String name, @NotNull LocalDate cutOverDate) {
}
