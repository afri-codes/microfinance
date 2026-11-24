package tz.com.microfinace.migration.dto;

import tz.com.microfinace.migration.entities.MigrationStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public record MigrationResponse(UUID id, String name, LocalDate cutOverDate, MigrationStatus status, Map<String, Long> files, UUID createdBy,
                                LocalDateTime createdAt, UUID checkedBy, LocalDateTime checkedAt, UUID approvedBy, LocalDateTime approvedAt,
                                String approvalComment, UUID completedBy, LocalDateTime completedAt, UUID journalEntryId, String lastError,
                                MigrationReport report) {
}
