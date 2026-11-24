package tz.com.microfinace.migration.dto;

import tz.com.microfinace.migration.entities.MigrationKind;
import tz.com.microfinace.migration.entities.MigrationRow;
import tz.com.microfinace.migration.entities.RowStatus;

import java.util.UUID;

public record MigrationRowResponse(UUID id, MigrationKind kind, int rowNo, String legacyRef, RowStatus status, String error, UUID recordId,
                                   String recordNo, String data) {
    public static MigrationRowResponse of(MigrationRow r) {
        return new MigrationRowResponse(r.getId(), r.getKind(), r.getRowNo(), r.getLegacyRef(), r.getStatus(), r.getError(), r.getRecordId(),
                r.getRecordNo(), r.getData());
    }
}
