package tz.com.microfinace.fieldOps.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.dto.CommitteeMemberDto;
import tz.com.microfinace.fieldOps.dto.CommitteeRequest;
import tz.com.microfinace.fieldOps.dto.CommitteeResponse;
import tz.com.microfinace.fieldOps.entities.*;
import tz.com.microfinace.fieldOps.repositories.CommitteeRepository;
import tz.com.microfinace.fieldOps.repositories.OrgUnitRepository;
import tz.com.microfinace.fieldOps.repositories.StaffProfileRepository;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static tz.com.microfinace.fieldOps.services.OrgUnitServiceImpl.requireTenant;

@Service
@Slf4j
@RequiredArgsConstructor
public class CommitteeServiceImpl implements CommitteeService {
    private final CommitteeRepository committeeRepository;
    private final OrgUnitRepository orgUnitRepository;
    private final StaffProfileRepository staffProfileRepository;

    @Override
    @Transactional(readOnly = true)
    public List<CommitteeResponse> getCommittees(AuthContext ctx) {
        return committeeRepository.findByTenantIdOrderByName(requireTenant(ctx)).stream().map(CommitteeResponse::from).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public CommitteeResponse getCommittee(UUID committeeId, AuthContext ctx) {
        return CommitteeResponse.from(find(committeeId, ctx));
    }

    @Override
    @Transactional
    public CommitteeResponse createCommittee(CommitteeRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Committee committee = new Committee();
        committee.setTenantId(tenantId);
        committee.setActive(true);
        apply(committee, request, tenantId);
        committee.setCreatedBy(ctx.userId());
        committee = committeeRepository.save(committee);
        log.info("Committee {} created by {}", committee.getName(), ctx.userId());
        return CommitteeResponse.from(committee);
    }

    @Override
    @Transactional
    public CommitteeResponse updateCommittee(UUID committeeId, CommitteeRequest request, AuthContext ctx) {
        Committee committee = find(committeeId, ctx);
        if (!committee.isActive()) {
            throw new AfriException("The committee is inactive", ResponseEnum.VALIDATION_ERROR);
        }
        apply(committee, request, committee.getTenantId());
        committee.setUpdatedBy(ctx.userId());
        return CommitteeResponse.from(committeeRepository.save(committee));
    }

    @Override
    @Transactional
    public CommitteeResponse deactivateCommittee(UUID committeeId, AuthContext ctx) {
        Committee committee = find(committeeId, ctx);
        committee.setActive(false);
        committee.setUpdatedBy(ctx.userId());
        log.info("Committee {} deactivated by {}", committee.getName(), ctx.userId());
        return CommitteeResponse.from(committeeRepository.save(committee));
    }

    /** One chair, distinct members who are active staff of the institution, and a quorum the members can reach. */
    private void apply(Committee committee, CommitteeRequest request, UUID tenantId) {
        OrgUnit unit = orgUnitRepository.findByIdAndTenantId(request.getOrgUnitId(), tenantId)
                .orElseThrow(() -> new AfriException("Unit not found", ResponseEnum.VALIDATION_ERROR));
        if (!unit.isActive()) {
            throw new AfriException(unit.getName() + " is closed", ResponseEnum.VALIDATION_ERROR);
        }
        List<CommitteeMemberDto> members = request.getMembers() == null ? List.of() : request.getMembers();
        Set<UUID> seen = new HashSet<>();
        for (CommitteeMemberDto m : members) {
            if (!seen.add(m.getUserId())) {
                throw new AfriException("A member is listed twice", ResponseEnum.VALIDATION_ERROR);
            }
            StaffProfile staff = staffProfileRepository.findByTenantIdAndUserId(tenantId, m.getUserId())
                    .orElseThrow(() -> new AfriException("Committee members must have a staff profile", ResponseEnum.VALIDATION_ERROR));
            if (staff.getStatus() != StaffStatus.ACTIVE) {
                throw new AfriException(staff.getFullName() + " is not active", ResponseEnum.VALIDATION_ERROR);
            }
        }
        if (members.stream().filter(m -> m.getRole() == CommitteeRole.CHAIR).count() != 1) {
            throw new AfriException("A committee has exactly one chair", ResponseEnum.VALIDATION_ERROR);
        }
        if (request.getQuorum() > members.size()) {
            throw new AfriException("The quorum cannot be more than the " + members.size() + " members", ResponseEnum.VALIDATION_ERROR);
        }
        committee.setOrgUnitId(unit.getId());
        committee.setName(request.getName().trim());
        committee.setType(request.getType());
        committee.setQuorum(request.getQuorum());
        committee.getMembers().clear();
        members.forEach(m -> committee.getMembers().add(new CommitteeMember(m.getUserId(), m.getRole())));
    }

    private Committee find(UUID committeeId, AuthContext ctx) {
        return committeeRepository.findByIdAndTenantId(committeeId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Committee not found", ResponseEnum.NOT_FOUND));
    }
}
