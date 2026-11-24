package tz.com.microfinace.migration.dto;

import jakarta.validation.constraints.Size;

public record MigrationCommentRequest(@Size(max = 500) String comment) {
}
