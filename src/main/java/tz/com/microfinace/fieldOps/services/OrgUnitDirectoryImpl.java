package tz.com.microfinace.fieldOps.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.fieldOps.entities.OrgUnit;
import tz.com.microfinace.fieldOps.repositories.OrgUnitRepository;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrgUnitDirectoryImpl implements OrgUnitDirectory {
    private final OrgUnitRepository orgUnitRepository;

    @Override
    @Transactional(readOnly = true)
    public void requireOperatingUnit(UUID tenantId, UUID orgUnitId) {
        OrgUnit unit = active(tenantId, orgUnitId);
        if (!unit.getType().isOperating()) {
            throw new AfriException(unit.getName() + " is a " + unit.getType() + "; choose a branch or service centre",
                    ResponseEnum.VALIDATION_ERROR);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void requireActiveUnit(UUID tenantId, UUID orgUnitId) {
        active(tenantId, orgUnitId);
    }

    private OrgUnit active(UUID tenantId, UUID orgUnitId) {
        // Another institution's unit is reported like a missing one
        OrgUnit unit = tenantId == null ? null : orgUnitRepository.findByIdAndTenantId(orgUnitId, tenantId).orElse(null);
        if (unit == null) {
            throw new AfriException("Branch or unit not found", ResponseEnum.VALIDATION_ERROR);
        }
        if (!unit.isActive()) {
            throw new AfriException(unit.getName() + " is closed", ResponseEnum.VALIDATION_ERROR);
        }
        return unit;
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<UUID> headOffice(UUID tenantId) {
        return orgUnitRepository.findByTenantIdOrderByPath(tenantId).stream()
                .filter(u -> u.getType() == tz.com.microfinace.fieldOps.entities.OrgUnitType.HEAD_OFFICE).map(OrgUnit::getId).findFirst();
    }
}
