package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.constraints.NotNull;
import tz.com.microfinace.fieldOps.entities.CommitteeRole;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CommitteeMemberDto {
    @NotNull
    private UUID userId;
    @NotNull
    private CommitteeRole role;
}
