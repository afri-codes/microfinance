package tz.com.microfinace.fieldOps.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.dto.UserResponse;
import tz.com.microfinace.auth.entities.ApprovalStatus;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.dto.*;
import tz.com.microfinace.fieldOps.entities.*;
import tz.com.microfinace.fieldOps.repositories.FieldAssignmentRepository;
import tz.com.microfinace.fieldOps.repositories.OrgUnitRepository;
import tz.com.microfinace.fieldOps.repositories.StaffProfileRepository;
import tz.com.microfinace.fieldOps.repositories.StaffTransferRepository;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static tz.com.microfinace.fieldOps.services.OrgUnitServiceImpl.requireTenant;

@Service
@Slf4j
@RequiredArgsConstructor
public class StaffServiceImpl implements StaffService {
    private final StaffProfileRepository staffProfileRepository;
    private final StaffTransferRepository staffTransferRepository;
    private final FieldAssignmentRepository fieldAssignmentRepository;
    private final OrgUnitRepository orgUnitRepository;
    private final UserService userService;
    private final CustomerService customerService;

    @Override
    @Transactional(readOnly = true)
    public List<StaffProfileResponse> getStaff(UUID orgUnitId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        List<StaffProfile> staff = orgUnitId == null
                ? staffProfileRepository.findByTenantIdOrderByFullName(tenantId)
                : staffProfileRepository.findByTenantIdAndOrgUnitIdOrderByFullName(tenantId, orgUnitId);
        Map<UUID, String> unitNames = orgUnitRepository.findByTenantIdOrderByPath(tenantId).stream()
                .collect(Collectors.toMap(OrgUnit::getId, OrgUnit::getName));
        return staff.stream().map(p -> response(p, unitNames.get(p.getOrgUnitId()), null)).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public StaffProfileResponse getStaffProfile(UUID profileId, AuthContext ctx) {
        StaffProfile profile = find(profileId, ctx);
        List<StaffTransferResponse> transfers = staffTransferRepository.findByStaffProfileIdOrderByCreatedAtDesc(profileId).stream()
                .map(StaffTransferResponse::from).toList();
        return response(profile, unitName(profile), transfers);
    }

    @Override
    @Transactional
    public StaffProfileResponse createStaffProfile(StaffProfileRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        UserResponse user = userService.getUser(request.getUserId(), ctx); // not found unless a user of this institution
        if (user.getApprovalStatus() == ApprovalStatus.REJECTED) {
            throw new AfriException("The user account was rejected", ResponseEnum.VALIDATION_ERROR);
        }
        if (staffProfileRepository.existsByTenantIdAndUserId(tenantId, user.getId())) {
            throw new AfriException(user.getName() + " already has a staff profile", ResponseEnum.VALIDATION_ERROR);
        }
        OrgUnit unit = placementUnit(tenantId, request.getOrgUnitId());
        StaffProfile profile = new StaffProfile();
        profile.setTenantId(tenantId);
        profile.setUserId(user.getId());
        profile.setFullName(user.getName());
        profile.setOrgUnitId(unit.getId());
        profile.setEmployeeNo(employeeNo(tenantId, request.getEmployeeNo(), null));
        profile.setJobTitle(blankToNull(request.getJobTitle()));
        profile.setStaffFunction(request.getStaffFunction());
        profile.setStatus(StaffStatus.ACTIVE);
        profile.setCreatedBy(ctx.userId());
        profile = staffProfileRepository.save(profile);
        userService.assignBranch(tenantId, user.getId(), branchOf(unit), ctx.userId());
        log.info("Staff profile for user {} at {} created by {}", user.getId(), unit.getCode(), ctx.userId());
        return response(profile, unit.getName(), List.of());
    }

    @Override
    @Transactional
    public StaffProfileResponse updateStaffProfile(UUID profileId, StaffUpdateRequest request, AuthContext ctx) {
        StaffProfile profile = find(profileId, ctx);
        UUID tenantId = profile.getTenantId();
        if (profile.getStatus() == StaffStatus.ACTIVE && request.getStatus() == StaffStatus.INACTIVE) {
            long customers = customerService.countOpenByOfficer(tenantId, profile.getUserId());
            if (customers > 0) {
                throw new AfriException(profile.getFullName() + " still looks after " + customers
                        + " customer(s); transfer the portfolio first", ResponseEnum.VALIDATION_ERROR);
            }
            endAssignments(tenantId, profile.getUserId(), ctx.userId());
        }
        profile.setEmployeeNo(employeeNo(tenantId, request.getEmployeeNo(), profile.getEmployeeNo()));
        profile.setJobTitle(blankToNull(request.getJobTitle()));
        profile.setStaffFunction(request.getStaffFunction());
        profile.setStatus(request.getStatus());
        profile.setUpdatedBy(ctx.userId());
        return response(staffProfileRepository.save(profile), unitName(profile), null);
    }

    @Override
    @Transactional
    public StaffProfileResponse transferStaff(UUID profileId, StaffTransferRequest request, AuthContext ctx) {
        StaffProfile profile = find(profileId, ctx);
        UUID tenantId = profile.getTenantId();
        if (profile.getStatus() != StaffStatus.ACTIVE) {
            throw new AfriException(profile.getFullName() + " is not active", ResponseEnum.VALIDATION_ERROR);
        }
        if (request.getToOrgUnitId().equals(profile.getOrgUnitId())) {
            throw new AfriException(profile.getFullName() + " already works there", ResponseEnum.VALIDATION_ERROR);
        }
        OrgUnit target = placementUnit(tenantId, request.getToOrgUnitId());
        int moved = 0;
        long customers = customerService.countOpenByOfficer(tenantId, profile.getUserId());
        if (customers > 0) {
            if (request.getPortfolioSuccessorUserId() == null) {
                throw new AfriException(profile.getFullName() + " looks after " + customers
                        + " customer(s); name the officer who takes them over", ResponseEnum.VALIDATION_ERROR);
            }
            requireSuccessor(tenantId, profile.getUserId(), request.getPortfolioSuccessorUserId());
            moved = customerService.reassignPortfolio(tenantId, profile.getUserId(), request.getPortfolioSuccessorUserId(), ctx.userId());
        }
        endAssignments(tenantId, profile.getUserId(), ctx.userId());

        StaffTransfer transfer = new StaffTransfer();
        transfer.setTenantId(tenantId);
        transfer.setStaffProfileId(profile.getId());
        transfer.setFromOrgUnitId(profile.getOrgUnitId());
        transfer.setToOrgUnitId(target.getId());
        transfer.setReason(request.getReason());
        transfer.setPortfolioSuccessorId(moved > 0 ? request.getPortfolioSuccessorUserId() : null);
        transfer.setCustomersReassigned(moved);
        transfer.setCreatedBy(ctx.userId());
        staffTransferRepository.save(transfer);

        profile.setOrgUnitId(target.getId());
        profile.setUpdatedBy(ctx.userId());
        staffProfileRepository.save(profile);
        userService.assignBranch(tenantId, profile.getUserId(), branchOf(target), ctx.userId());
        log.info("{} transferred to {} by {} ({} customers handed over)", profile.getUserId(), target.getCode(), ctx.userId(), moved);
        return getStaffProfile(profileId, ctx);
    }

    @Override
    @Transactional
    public int transferPortfolio(PortfolioTransferRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        userService.getUser(request.getFromOfficerUserId(), ctx); // must be a user of this institution
        requireSuccessor(tenantId, request.getFromOfficerUserId(), request.getToOfficerUserId());
        int moved = customerService.reassignPortfolio(tenantId, request.getFromOfficerUserId(), request.getToOfficerUserId(), ctx.userId());
        if (moved == 0) {
            throw new AfriException("The officer has no open customers to hand over", ResponseEnum.VALIDATION_ERROR);
        }
        log.info("Portfolio of {} handed to {} by {}: {}", request.getFromOfficerUserId(), request.getToOfficerUserId(), ctx.userId(),
                request.getReason());
        return moved;
    }

    /** The officer taking over customers is a different, active staff member of the institution. */
    private void requireSuccessor(UUID tenantId, UUID fromUserId, UUID successorUserId) {
        if (successorUserId.equals(fromUserId)) {
            throw new AfriException("Choose a different officer to take over the customers", ResponseEnum.VALIDATION_ERROR);
        }
        StaffProfile successor = staffProfileRepository.findByTenantIdAndUserId(tenantId, successorUserId)
                .orElseThrow(() -> new AfriException("The officer taking over has no staff profile", ResponseEnum.VALIDATION_ERROR));
        if (successor.getStatus() != StaffStatus.ACTIVE) {
            throw new AfriException(successor.getFullName() + " is not active", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private void endAssignments(UUID tenantId, UUID officerUserId, UUID actorId) {
        List<FieldAssignment> current = fieldAssignmentRepository.findByTenantIdAndOfficerUserIdAndValidToIsNull(tenantId, officerUserId);
        for (FieldAssignment a : current) {
            a.setValidTo(LocalDate.now());
            a.setUpdatedBy(actorId);
        }
        fieldAssignmentRepository.saveAll(current);
    }

    /** Staff work at the head office, a region, a branch or a service centre; village centres are visited, not staffed. */
    private OrgUnit placementUnit(UUID tenantId, UUID orgUnitId) {
        OrgUnit unit = orgUnitRepository.findByIdAndTenantId(orgUnitId, tenantId)
                .orElseThrow(() -> new AfriException("Unit not found", ResponseEnum.VALIDATION_ERROR));
        if (!unit.isActive()) {
            throw new AfriException(unit.getName() + " is closed", ResponseEnum.VALIDATION_ERROR);
        }
        if (unit.getType() == OrgUnitType.CENTRE) {
            throw new AfriException("Staff are placed at a branch or office; use a field assignment for a centre",
                    ResponseEnum.VALIDATION_ERROR);
        }
        return unit;
    }

    /** The branch recorded on the user account (and token): the unit itself when business is done there. */
    private static UUID branchOf(OrgUnit unit) {
        return unit.getType().isOperating() ? unit.getId() : null;
    }

    private String employeeNo(UUID tenantId, String requested, String current) {
        String no = blankToNull(requested);
        if (no == null) {
            return null;
        }
        no = no.toUpperCase(Locale.ROOT);
        if (!no.equalsIgnoreCase(current) && staffProfileRepository.existsByTenantIdAndEmployeeNoIgnoreCase(tenantId, no)) {
            throw new AfriException("Employee number " + no + " is already used", ResponseEnum.VALIDATION_ERROR);
        }
        return no;
    }

    private String unitName(StaffProfile profile) {
        return orgUnitRepository.findByIdAndTenantId(profile.getOrgUnitId(), profile.getTenantId()).map(OrgUnit::getName).orElse(null);
    }

    private StaffProfile find(UUID profileId, AuthContext ctx) {
        return staffProfileRepository.findByIdAndTenantId(profileId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Staff profile not found", ResponseEnum.NOT_FOUND));
    }

    private static StaffProfileResponse response(StaffProfile p, String unitName, List<StaffTransferResponse> transfers) {
        return new StaffProfileResponse(p.getId(), p.getUserId(), p.getFullName(), p.getOrgUnitId(), unitName, p.getEmployeeNo(),
                p.getJobTitle(), p.getStaffFunction(), p.getStatus(), transfers);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
