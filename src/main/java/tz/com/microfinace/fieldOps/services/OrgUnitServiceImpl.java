package tz.com.microfinace.fieldOps.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.dto.*;
import tz.com.microfinace.fieldOps.entities.OrgUnit;
import tz.com.microfinace.fieldOps.entities.OrgUnitStatus;
import tz.com.microfinace.fieldOps.entities.OrgUnitType;
import tz.com.microfinace.fieldOps.entities.StaffStatus;
import tz.com.microfinace.fieldOps.repositories.CommitteeRepository;
import tz.com.microfinace.fieldOps.repositories.FieldAssignmentRepository;
import tz.com.microfinace.fieldOps.repositories.OrgUnitRepository;
import tz.com.microfinace.fieldOps.repositories.StaffProfileRepository;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDateTime;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class OrgUnitServiceImpl implements OrgUnitService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.common.PlanAllowance planAllowance;

    static final String HEAD_OFFICE_CODE = "HO";
    /** The path holds the unit's own id, which exists only after the insert. */
    private static final String PENDING_PATH = "pending/";

    private final OrgUnitRepository orgUnitRepository;
    private final StaffProfileRepository staffProfileRepository;
    private final FieldAssignmentRepository fieldAssignmentRepository;
    private final CommitteeRepository committeeRepository;
    private final TenantService tenantService;
    private final List<OrgUnitClosureCheck> closureChecks;

    @Override
    @Transactional
    public List<OrgUnitResponse> getTree(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ensureHeadOffice(tenantId, ctx.userId());
        // Ordered by path, so every parent comes before its children
        Map<UUID, OrgUnitResponse> byId = new LinkedHashMap<>();
        List<OrgUnitResponse> roots = new ArrayList<>();
        for (OrgUnit unit : orgUnitRepository.findByTenantIdOrderByPath(tenantId)) {
            OrgUnitResponse node = OrgUnitResponse.from(unit);
            node.setChildren(new ArrayList<>());
            byId.put(unit.getId(), node);
            OrgUnitResponse parent = unit.getParentId() == null ? null : byId.get(unit.getParentId());
            if (parent == null) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrgUnitResponse> getUnits(OrgUnitType type, OrgUnitStatus status, AuthContext ctx) {
        return orgUnitRepository.findByTenantIdOrderByPath(requireTenant(ctx)).stream()
                .filter(u -> type == null || u.getType() == type)
                .filter(u -> status == null || u.getStatus() == status)
                .map(OrgUnitResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public OrgUnitResponse getUnit(UUID unitId, AuthContext ctx) {
        return OrgUnitResponse.from(find(unitId, ctx));
    }

    @Override
    @Transactional
    public OrgUnitResponse createUnit(OrgUnitRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (request.getType() == OrgUnitType.HEAD_OFFICE) {
            throw new AfriException("The head office is created with the institution; add regions and branches under it",
                    ResponseEnum.VALIDATION_ERROR);
        }
        if (planAllowance != null && request.getType() != null && request.getType().isOperating()) planAllowance.requireRoom(tenantId, tz.com.microfinace.common.PlanAllowance.Resource.BRANCHES, 1); // BP-02
        ensureHeadOffice(tenantId, ctx.userId());
        if (request.getParentId() == null) {
            throw new AfriException("Choose the unit this " + request.getType() + " belongs to", ResponseEnum.VALIDATION_ERROR);
        }
        OrgUnit parent = find(request.getParentId(), ctx);
        requireParent(parent, request.getType());
        String code = request.getCode().trim().toUpperCase(Locale.ROOT);
        if (orgUnitRepository.existsByTenantIdAndCodeIgnoreCase(tenantId, code)) {
            throw new AfriException("Unit code " + code + " is already used", ResponseEnum.VALIDATION_ERROR);
        }
        OrgUnit unit = new OrgUnit();
        unit.setTenantId(tenantId);
        unit.setParentId(parent.getId());
        unit.setType(request.getType());
        unit.setCode(code);
        unit.setName(request.getName().trim());
        unit.setStatus(OrgUnitStatus.ACTIVE);
        unit.setCurrency(request.getCurrency() != null ? request.getCurrency() : parent.getCurrency());
        applyDetails(unit, request.getGlSegment(), request.getAddressLine(), request.getCity(), request.getRegion(),
                request.getCountryCode(), request.getLatitude(), request.getLongitude(), request.getPhone(), request.getEmail(),
                request.getOpeningDate(), request.getWorkingDays());
        unit.setCreatedBy(ctx.userId());
        unit.setPath(parent.getPath() + PENDING_PATH); // replaced below, in the same transaction, once the id exists
        unit = orgUnitRepository.save(unit);
        unit.setPath(parent.getPath() + unit.getId() + "/");
        log.info("{} {} created under {} by {}", unit.getType(), code, parent.getCode(), ctx.userId());
        return OrgUnitResponse.from(orgUnitRepository.save(unit));
    }

    @Override
    @Transactional
    public OrgUnitResponse updateUnit(UUID unitId, OrgUnitUpdateRequest request, AuthContext ctx) {
        OrgUnit unit = findActive(unitId, ctx);
        unit.setName(request.getName().trim());
        applyDetails(unit, request.getGlSegment(), request.getAddressLine(), request.getCity(), request.getRegion(),
                request.getCountryCode(), request.getLatitude(), request.getLongitude(), request.getPhone(), request.getEmail(),
                request.getOpeningDate(), request.getWorkingDays());
        unit.setUpdatedBy(ctx.userId());
        return OrgUnitResponse.from(orgUnitRepository.save(unit));
    }

    @Override
    @Transactional
    public OrgUnitResponse moveUnit(UUID unitId, MoveRequest request, AuthContext ctx) {
        OrgUnit unit = findActive(unitId, ctx);
        if (unit.getType() == OrgUnitType.HEAD_OFFICE) {
            throw new AfriException("The head office cannot be moved", ResponseEnum.VALIDATION_ERROR);
        }
        OrgUnit parent = find(request.getParentId(), ctx);
        if (parent.getId().equals(unit.getParentId())) {
            throw new AfriException(unit.getName() + " is already under " + parent.getName(), ResponseEnum.VALIDATION_ERROR);
        }
        if (parent.getPath().startsWith(unit.getPath())) {
            throw new AfriException("A unit cannot be moved under itself or one of its own units", ResponseEnum.VALIDATION_ERROR);
        }
        requireParent(parent, unit.getType());
        String oldPath = unit.getPath();
        String newPath = parent.getPath() + unit.getId() + "/";
        List<OrgUnit> subtree = orgUnitRepository.findSubtree(unit.getTenantId(), oldPath);
        for (OrgUnit u : subtree) {
            u.setPath(newPath + u.getPath().substring(oldPath.length()));
            u.setUpdatedBy(ctx.userId());
        }
        UUID oldParent = unit.getParentId();
        unit.setParentId(parent.getId());
        orgUnitRepository.saveAll(subtree);
        log.info("{} {} moved from {} to {} by {} ({} units): {}", unit.getType(), unit.getCode(), oldParent, parent.getCode(),
                ctx.userId(), subtree.size(), request.getReason());
        return OrgUnitResponse.from(unit);
    }

    @Override
    @Transactional
    public OrgUnitResponse requestCashLimit(UUID unitId, CashLimitRequest request, AuthContext ctx) {
        OrgUnit unit = findActive(unitId, ctx);
        if (!unit.getType().isOperating()) {
            throw new AfriException("Cash limits apply to branches and service centres", ResponseEnum.VALIDATION_ERROR);
        }
        if (unit.getPendingCashLimit() != null) {
            throw new AfriException("A cash limit change is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        if (unit.getCurrency() != null && !unit.getCurrency().equals(request.getCurrency())) {
            throw new AfriException(unit.getName() + " works in " + unit.getCurrency(), ResponseEnum.VALIDATION_ERROR);
        }
        unit.setCurrency(request.getCurrency());
        unit.setPendingCashLimit(request.getAmount());
        unit.setCashLimitReason(request.getReason());
        unit.setCashLimitRequestedBy(ctx.userId());
        unit.setCashLimitRequestedAt(LocalDateTime.now());
        log.info("Cash limit {} {} requested for {} by {}", request.getAmount(), request.getCurrency(), unit.getCode(), ctx.userId());
        return OrgUnitResponse.from(orgUnitRepository.save(unit));
    }

    @Override
    @Transactional
    public OrgUnitResponse approveCashLimit(UUID unitId, AuthContext ctx) {
        OrgUnit unit = findPendingCashLimit(unitId, ctx);
        AccessChangeRequest.requireDifferent(unit.getCashLimitRequestedBy(), ctx.userId());
        log.info("Cash limit of {} changed from {} to {}; requested by {}, approved by {}", unit.getCode(), unit.getCashLimit(),
                unit.getPendingCashLimit(), unit.getCashLimitRequestedBy(), ctx.userId());
        unit.setCashLimit(unit.getPendingCashLimit());
        clearCashLimitRequest(unit);
        unit.setUpdatedBy(ctx.userId());
        return OrgUnitResponse.from(orgUnitRepository.save(unit));
    }

    @Override
    @Transactional
    public OrgUnitResponse rejectCashLimit(UUID unitId, AuthContext ctx) {
        OrgUnit unit = findPendingCashLimit(unitId, ctx);
        AccessChangeRequest.requireDifferent(unit.getCashLimitRequestedBy(), ctx.userId());
        log.info("Cash limit {} for {} rejected by {}", unit.getPendingCashLimit(), unit.getCode(), ctx.userId());
        clearCashLimitRequest(unit);
        unit.setUpdatedBy(ctx.userId());
        return OrgUnitResponse.from(orgUnitRepository.save(unit));
    }

    @Override
    @Transactional
    public OrgUnitResponse closeUnit(UUID unitId, ReasonDto request, AuthContext ctx) {
        OrgUnit unit = findActive(unitId, ctx);
        UUID tenantId = unit.getTenantId();
        if (unit.getType() == OrgUnitType.HEAD_OFFICE) {
            throw new AfriException("The head office cannot be closed", ResponseEnum.VALIDATION_ERROR);
        }
        if (request == null || request.getReason() == null || request.getReason().isBlank()) {
            throw new AfriException("Give the reason for closing " + unit.getName(), ResponseEnum.VALIDATION_ERROR);
        }
        List<String> blockers = new ArrayList<>();
        if (orgUnitRepository.existsByTenantIdAndParentIdAndStatus(tenantId, unitId, OrgUnitStatus.ACTIVE)) {
            blockers.add("Close or move the units under it first");
        }
        if (staffProfileRepository.existsByTenantIdAndOrgUnitIdAndStatus(tenantId, unitId, StaffStatus.ACTIVE)) {
            blockers.add("Transfer its staff first");
        }
        if (!fieldAssignmentRepository.findByTenantIdAndOrgUnitIdAndValidToIsNull(tenantId, unitId).isEmpty()) {
            blockers.add("End the field assignments to it first");
        }
        if (committeeRepository.existsByTenantIdAndOrgUnitIdAndActiveTrue(tenantId, unitId)) {
            blockers.add("Deactivate its committees first");
        }
        closureChecks.forEach(check -> check.blockingReason(tenantId, unitId).ifPresent(blockers::add));
        if (!blockers.isEmpty()) {
            throw new AfriException(unit.getName() + " cannot be closed: " + String.join("; ", blockers), ResponseEnum.VALIDATION_ERROR);
        }
        unit.setStatus(OrgUnitStatus.CLOSED);
        unit.setClosedAt(LocalDateTime.now());
        unit.setClosedBy(ctx.userId());
        unit.setCloseReason(request.getReason());
        clearCashLimitRequest(unit);
        unit.setUpdatedBy(ctx.userId());
        log.info("{} {} closed by {}: {}", unit.getType(), unit.getCode(), ctx.userId(), request.getReason());
        return OrgUnitResponse.from(orgUnitRepository.save(unit));
    }

    @Override
    @Transactional
    public void ensureHeadOffice(UUID tenantId, UUID actorId) {
        if (orgUnitRepository.existsByTenantIdAndType(tenantId, OrgUnitType.HEAD_OFFICE)) {
            return;
        }
        TenantResponse tenant = tenantService.getTenant(tenantId);
        OrgUnit head = new OrgUnit();
        head.setTenantId(tenantId);
        head.setType(OrgUnitType.HEAD_OFFICE);
        head.setCode(HEAD_OFFICE_CODE);
        head.setGlSegment(HEAD_OFFICE_CODE);
        head.setName(tenant.getLegalName() + " Head Office");
        head.setStatus(OrgUnitStatus.ACTIVE);
        head.setCountryCode(tenant.getCountryCode());
        head.setCurrency(baseCurrency(tenantId));
        head.setCreatedBy(actorId);
        head.setPath("/" + PENDING_PATH);
        head = orgUnitRepository.save(head);
        head.setPath("/" + head.getId() + "/");
        orgUnitRepository.save(head);
        log.info("Head office created for tenant {}", tenant.getCode());
    }

    private String baseCurrency(UUID tenantId) {
        try {
            return tenantService.getSettings(tenantId).getBaseCurrency();
        } catch (AfriException e) {
            return null; // settings not set up yet; the currency is given per unit
        }
    }

    private static void requireParent(OrgUnit parent, OrgUnitType childType) {
        if (!parent.isActive()) {
            throw new AfriException(parent.getName() + " is closed", ResponseEnum.VALIDATION_ERROR);
        }
        if (!childType.allowedParents().contains(parent.getType())) {
            throw new AfriException("A " + childType + " cannot be placed under a " + parent.getType()
                    + "; allowed: " + childType.allowedParents(), ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static void applyDetails(OrgUnit unit, String glSegment, String addressLine, String city, String region,
                                     String countryCode, java.math.BigDecimal latitude, java.math.BigDecimal longitude,
                                     String phone, String email, java.time.LocalDate openingDate, Set<java.time.DayOfWeek> workingDays) {
        String segment = blankToNull(glSegment);
        unit.setGlSegment(segment != null ? segment.toUpperCase(Locale.ROOT) : unit.getCode()); // the code unless given
        unit.setAddressLine(blankToNull(addressLine));
        unit.setCity(blankToNull(city));
        unit.setRegion(blankToNull(region));
        if (countryCode != null) {
            unit.setCountryCode(countryCode);
        }
        unit.setLatitude(latitude);
        unit.setLongitude(longitude);
        unit.setPhone(blankToNull(phone));
        unit.setEmail(blankToNull(email));
        unit.setOpeningDate(openingDate);
        unit.getWorkingDays().clear();
        if (workingDays != null) {
            unit.getWorkingDays().addAll(workingDays);
        }
    }

    private static void clearCashLimitRequest(OrgUnit unit) {
        unit.setPendingCashLimit(null);
        unit.setCashLimitReason(null);
        unit.setCashLimitRequestedBy(null);
        unit.setCashLimitRequestedAt(null);
    }

    private OrgUnit findPendingCashLimit(UUID unitId, AuthContext ctx) {
        OrgUnit unit = findActive(unitId, ctx);
        if (unit.getPendingCashLimit() == null) {
            throw new AfriException("No cash limit change is waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        return unit;
    }

    private OrgUnit findActive(UUID unitId, AuthContext ctx) {
        OrgUnit unit = find(unitId, ctx);
        if (!unit.isActive()) {
            throw new AfriException(unit.getName() + " is closed", ResponseEnum.VALIDATION_ERROR);
        }
        return unit;
    }

    private OrgUnit find(UUID unitId, AuthContext ctx) {
        // Another institution's unit is "not found", so its existence is not revealed
        return orgUnitRepository.findByIdAndTenantId(unitId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Unit not found", ResponseEnum.NOT_FOUND));
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Branches belong to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
