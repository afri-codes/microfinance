package tz.com.microfinace.fieldOps.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.fieldOps.entities.Committee;
import tz.com.microfinace.fieldOps.entities.CommitteeMember;
import tz.com.microfinace.fieldOps.entities.CommitteeType;
import tz.com.microfinace.fieldOps.entities.OrgUnit;
import tz.com.microfinace.fieldOps.repositories.CommitteeRepository;
import tz.com.microfinace.fieldOps.repositories.OrgUnitRepository;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CommitteeDirectoryImpl implements CommitteeDirectory {
    private final CommitteeRepository committeeRepository;
    private final OrgUnitRepository orgUnitRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<CommitteeView> committeeOfType(UUID tenantId, UUID branchId, String type) {
        CommitteeType wanted = CommitteeType.valueOf(type);
        OrgUnit unit = orgUnitRepository.findByIdAndTenantId(branchId, tenantId).orElse(null);
        if (unit == null) return Optional.empty();
        List<UUID> chain = Arrays.stream(unit.getPath().split("/")).filter(s -> !s.isBlank()).map(UUID::fromString).collect(Collectors.toList());
        Collections.reverse(chain);
        List<Committee> active = committeeRepository.findByTenantIdOrderByName(tenantId).stream().filter(c -> c.isActive() && c.getType() == wanted).toList();
        for (UUID unitId : chain) {
            Optional<Committee> found = active.stream().filter(c -> c.getOrgUnitId().equals(unitId)).findFirst();
            if (found.isPresent()) return Optional.of(view(found.get()));
        }
        return Optional.empty();
    }

    private static CommitteeView view(Committee c) {
        return new CommitteeView(c.getId(), c.getName(), c.getQuorum(), c.getMembers().stream().map(CommitteeMember::getUserId).collect(Collectors.toSet()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CommitteeView> committeeFor(UUID tenantId, UUID branchId) {
        OrgUnit unit = orgUnitRepository.findByIdAndTenantId(branchId, tenantId).orElse(null);
        if (unit == null) return Optional.empty();
        // The path lists the unit's ancestors from the head office down: look from the branch upwards
        List<UUID> chain = Arrays.stream(unit.getPath().split("/")).filter(s -> !s.isBlank()).map(UUID::fromString).collect(Collectors.toList());
        Collections.reverse(chain);
        List<Committee> active = committeeRepository.findByTenantIdOrderByName(tenantId).stream().filter(Committee::isActive).toList();
        for (UUID unitId : chain) {
            Optional<Committee> found = active.stream().filter(c -> c.getOrgUnitId().equals(unitId)).findFirst();
            if (found.isPresent()) {
                Committee c = found.get();
                return Optional.of(new CommitteeView(c.getId(), c.getName(), c.getQuorum(),
                        c.getMembers().stream().map(CommitteeMember::getUserId).collect(Collectors.toSet())));
            }
        }
        return Optional.empty();
    }
}
