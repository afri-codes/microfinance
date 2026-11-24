package tz.com.microfinace.fieldOps.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A credit (or other) committee at a level of the hierarchy, with members and quorum (BP-03 step 5, used by BP-20). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "committees")
public class Committee extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "org_unit_id", nullable = false)
    private UUID orgUnitId;
    @Column(nullable = false, length = 150)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CommitteeType type;
    /** Members who must vote for a decision to stand. */
    @Column(nullable = false)
    private int quorum;
    @Column(nullable = false)
    private boolean active;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "committee_members", joinColumns = @JoinColumn(name = "committee_id"))
    private List<CommitteeMember> members = new ArrayList<>();
}
