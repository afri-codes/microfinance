package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import tz.com.microfinace.fieldOps.entities.CommitteeType;

import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CommitteeRequest {
    @NotNull
    private UUID orgUnitId;
    @NotBlank
    @Size(max = 150)
    private String name;
    @NotNull
    private CommitteeType type;
    @Min(1)
    private int quorum;
    @NotEmpty
    private List<@Valid CommitteeMemberDto> members;
}
