package tz.com.microfinace.fieldOps.services;

import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.dto.*;
import tz.com.microfinace.fieldOps.entities.OrgUnitStatus;
import tz.com.microfinace.fieldOps.entities.OrgUnitType;

import java.util.List;
import java.util.UUID;

/** The institution's hierarchy: head office, regions, branches, service centres and village centres (FR-TEN-11, BP-03). */
public interface OrgUnitService {

    /** The whole hierarchy, nested from the head office. */
    List<OrgUnitResponse> getTree(AuthContext ctx);

    List<OrgUnitResponse> getUnits(OrgUnitType type, OrgUnitStatus status, AuthContext ctx);

    OrgUnitResponse getUnit(UUID unitId, AuthContext ctx);

    OrgUnitResponse createUnit(OrgUnitRequest request, AuthContext ctx);

    OrgUnitResponse updateUnit(UUID unitId, OrgUnitUpdateRequest request, AuthContext ctx);

    /** Places the unit and everything below it under another parent; never under itself or its descendants. */
    OrgUnitResponse moveUnit(UUID unitId, MoveRequest request, AuthContext ctx);

    /** Maker step: the new limit applies when a different user approves it. */
    OrgUnitResponse requestCashLimit(UUID unitId, CashLimitRequest request, AuthContext ctx);

    OrgUnitResponse approveCashLimit(UUID unitId, AuthContext ctx);

    OrgUnitResponse rejectCashLimit(UUID unitId, AuthContext ctx);

    /** Refused while active child units, active staff, current field assignments or other packages' blockers remain. */
    OrgUnitResponse closeUnit(UUID unitId, ReasonDto request, AuthContext ctx);

    /** Creates the root unit of an institution if it has none yet (called on activation and on first use). */
    void ensureHeadOffice(UUID tenantId, UUID actorId);
}
