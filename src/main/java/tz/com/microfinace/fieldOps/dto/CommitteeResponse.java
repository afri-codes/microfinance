package tz.com.microfinace.fieldOps.dto;

import tz.com.microfinace.fieldOps.entities.Committee;
import tz.com.microfinace.fieldOps.entities.CommitteeType;

import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CommitteeResponse {
    private UUID id;
    private UUID orgUnitId;
    private String name;
    private CommitteeType type;
    private int quorum;
    private boolean active;
    private List<CommitteeMemberDto> members;

    public static CommitteeResponse from(Committee c) {
        return new CommitteeResponse(c.getId(), c.getOrgUnitId(), c.getName(), c.getType(), c.getQuorum(), c.isActive(),
                c.getMembers().stream().map(m -> new CommitteeMemberDto(m.getUserId(), m.getRole())).toList());
    }
}
