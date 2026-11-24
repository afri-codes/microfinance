package tz.com.microfinace.fieldOps.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.dto.CommitteeMemberDto;
import tz.com.microfinace.fieldOps.dto.CommitteeRequest;
import tz.com.microfinace.fieldOps.dto.CommitteeResponse;
import tz.com.microfinace.fieldOps.entities.*;
import tz.com.microfinace.fieldOps.repositories.CommitteeRepository;
import tz.com.microfinace.fieldOps.repositories.OrgUnitRepository;
import tz.com.microfinace.fieldOps.repositories.StaffProfileRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CommitteeServiceImplTest {
    @Mock CommitteeRepository committeeRepository;
    @Mock OrgUnitRepository orgUnitRepository;
    @Mock StaffProfileRepository staffProfileRepository;
    @InjectMocks CommitteeServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext admin = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final UUID branchId = UUID.randomUUID();
    private UUID chair, member, inactive;

    @BeforeEach
    void setUp() {
        chair = staff(StaffStatus.ACTIVE);
        member = staff(StaffStatus.ACTIVE);
        inactive = staff(StaffStatus.INACTIVE);
        OrgUnit branch = new OrgUnit();
        branch.setId(branchId);
        branch.setStatus(OrgUnitStatus.ACTIVE);
        when(orgUnitRepository.findByIdAndTenantId(branchId, tenantId)).thenReturn(Optional.of(branch));
        when(committeeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void createsACommitteeWithOneChairAndAReachableQuorum() {
        CommitteeResponse created = service.createCommittee(request(2,
                new CommitteeMemberDto(chair, CommitteeRole.CHAIR), new CommitteeMemberDto(member, CommitteeRole.MEMBER)), admin);

        assertThat(created.isActive()).isTrue();
        assertThat(created.getMembers()).hasSize(2);
    }

    @Test
    void refusesInvalidMembership() {
        assertThatThrownBy(() -> service.createCommittee(request(1, new CommitteeMemberDto(member, CommitteeRole.MEMBER)), admin))
                .hasMessageContaining("exactly one chair");
        assertThatThrownBy(() -> service.createCommittee(request(3,
                new CommitteeMemberDto(chair, CommitteeRole.CHAIR), new CommitteeMemberDto(member, CommitteeRole.MEMBER)), admin))
                .hasMessageContaining("quorum");
        assertThatThrownBy(() -> service.createCommittee(request(1,
                new CommitteeMemberDto(chair, CommitteeRole.CHAIR), new CommitteeMemberDto(chair, CommitteeRole.MEMBER)), admin))
                .hasMessageContaining("twice");
        assertThatThrownBy(() -> service.createCommittee(request(1,
                new CommitteeMemberDto(chair, CommitteeRole.CHAIR), new CommitteeMemberDto(inactive, CommitteeRole.MEMBER)), admin))
                .hasMessageContaining("not active");
        assertThatThrownBy(() -> service.createCommittee(request(1, new CommitteeMemberDto(UUID.randomUUID(), CommitteeRole.CHAIR)), admin))
                .hasMessageContaining("staff profile");
    }

    private CommitteeRequest request(int quorum, CommitteeMemberDto... members) {
        return new CommitteeRequest(branchId, "Mwanza Credit Committee", CommitteeType.BRANCH_CREDIT, quorum, List.of(members));
    }

    private UUID staff(StaffStatus status) {
        StaffProfile p = new StaffProfile();
        p.setUserId(UUID.randomUUID());
        p.setFullName("Staff " + status);
        p.setStatus(status);
        when(staffProfileRepository.findByTenantIdAndUserId(tenantId, p.getUserId())).thenReturn(Optional.of(p));
        return p.getUserId();
    }
}
