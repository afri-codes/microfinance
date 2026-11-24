package tz.com.microfinace.fieldOps.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.dto.FieldAssignmentRequest;
import tz.com.microfinace.fieldOps.dto.FieldAssignmentResponse;
import tz.com.microfinace.fieldOps.entities.*;
import tz.com.microfinace.fieldOps.repositories.FieldAssignmentRepository;
import tz.com.microfinace.fieldOps.repositories.OrgUnitRepository;
import tz.com.microfinace.fieldOps.repositories.StaffProfileRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static tz.com.microfinace.fieldOps.services.OrgUnitServiceImpl.requireTenant;

@Service
@Slf4j
@RequiredArgsConstructor
public class FieldAssignmentServiceImpl implements FieldAssignmentService {
    private final FieldAssignmentRepository fieldAssignmentRepository;
    private final StaffProfileRepository staffProfileRepository;
    private final OrgUnitRepository orgUnitRepository;

    @Override
    @Transactional(readOnly = true)
    public List<FieldAssignmentResponse> getCurrent(UUID officerUserId, UUID orgUnitId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (officerUserId == null && orgUnitId == null) {
            throw new AfriException("Give an officer or a unit", ResponseEnum.VALIDATION_ERROR);
        }
        Stream<FieldAssignment> current = officerUserId != null
                ? fieldAssignmentRepository.findByTenantIdAndOfficerUserIdAndValidToIsNull(tenantId, officerUserId).stream()
                        .filter(a -> orgUnitId == null || orgUnitId.equals(a.getOrgUnitId()))
                : fieldAssignmentRepository.findByTenantIdAndOrgUnitIdAndValidToIsNull(tenantId, orgUnitId).stream();
        return current.map(FieldAssignmentResponse::from).toList();
    }

    @Override
    @Transactional
    public FieldAssignmentResponse assign(FieldAssignmentRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        StaffProfile officer = staffProfileRepository.findByTenantIdAndUserId(tenantId, request.getOfficerUserId())
                .orElseThrow(() -> new AfriException("The officer has no staff profile", ResponseEnum.VALIDATION_ERROR));
        if (officer.getStatus() != StaffStatus.ACTIVE) {
            throw new AfriException(officer.getFullName() + " is not active", ResponseEnum.VALIDATION_ERROR);
        }
        OrgUnit unit = orgUnitRepository.findByIdAndTenantId(request.getOrgUnitId(), tenantId)
                .orElseThrow(() -> new AfriException("Unit not found", ResponseEnum.VALIDATION_ERROR));
        if (!unit.isActive()) {
            throw new AfriException(unit.getName() + " is closed", ResponseEnum.VALIDATION_ERROR);
        }
        if (!unit.getType().isOperating() && unit.getType() != OrgUnitType.CENTRE) {
            throw new AfriException("Field officers cover branches, service centres and village centres", ResponseEnum.VALIDATION_ERROR);
        }
        if (fieldAssignmentRepository.existsByTenantIdAndOfficerUserIdAndOrgUnitIdAndValidToIsNull(tenantId, officer.getUserId(), unit.getId())) {
            throw new AfriException(officer.getFullName() + " already covers " + unit.getName(), ResponseEnum.VALIDATION_ERROR);
        }
        LocalDate from = request.getValidFrom() == null ? LocalDate.now() : request.getValidFrom();
        FieldAssignment assignment = new FieldAssignment();
        assignment.setTenantId(tenantId);
        assignment.setOfficerUserId(officer.getUserId());
        assignment.setOrgUnitId(unit.getId());
        assignment.setValidFrom(from);
        assignment.setCreatedBy(ctx.userId());
        log.info("Officer {} assigned to {} from {} by {}", officer.getUserId(), unit.getCode(), from, ctx.userId());
        return FieldAssignmentResponse.from(fieldAssignmentRepository.save(assignment));
    }

    @Override
    @Transactional
    public FieldAssignmentResponse end(UUID assignmentId, AuthContext ctx) {
        FieldAssignment assignment = fieldAssignmentRepository.findByIdAndTenantId(assignmentId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Field assignment not found", ResponseEnum.NOT_FOUND));
        if (assignment.getValidTo() != null) {
            throw new AfriException("The assignment has already ended", ResponseEnum.VALIDATION_ERROR);
        }
        LocalDate today = LocalDate.now();
        assignment.setValidTo(today.isBefore(assignment.getValidFrom()) ? assignment.getValidFrom() : today);
        assignment.setUpdatedBy(ctx.userId());
        return FieldAssignmentResponse.from(fieldAssignmentRepository.save(assignment));
    }
}
