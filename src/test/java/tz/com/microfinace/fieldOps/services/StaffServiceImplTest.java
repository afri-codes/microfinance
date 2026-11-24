package tz.com.microfinace.fieldOps.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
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
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StaffServiceImplTest {
    @Mock StaffProfileRepository staffProfileRepository;
    @Mock StaffTransferRepository staffTransferRepository;
    @Mock FieldAssignmentRepository fieldAssignmentRepository;
    @Mock OrgUnitRepository orgUnitRepository;
    @Mock UserService userService;
    @Mock CustomerService customerService;
    @InjectMocks StaffServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext admin = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private OrgUnit mwanza, arusha, region;

    @BeforeEach
    void setUp() {
        mwanza = unit(OrgUnitType.BRANCH, "MWZ");
        arusha = unit(OrgUnitType.BRANCH, "ARU");
        region = unit(OrgUnitType.REGION, "LAKE");
        when(staffProfileRepository.save(any())).thenAnswer(inv -> {
            StaffProfile p = inv.getArgument(0);
            if (p.getId() == null) p.setId(UUID.randomUUID());
            return p;
        });
        when(staffTransferRepository.findByStaffProfileIdOrderByCreatedAtDesc(any())).thenReturn(List.of());
    }

    @Test
    void createsAProfileAndSetsTheUsersBranch() {
        UserResponse user = user(ApprovalStatus.APPROVED);

        StaffProfileResponse created = service.createStaffProfile(
                new StaffProfileRequest(user.getId(), mwanza.getId(), "emp-7", "Loan Officer", StaffFunction.LOAN_OFFICER), admin);

        assertThat(created.getFullName()).isEqualTo("Juma Hassan");
        assertThat(created.getEmployeeNo()).isEqualTo("EMP-7");
        assertThat(created.getOrgUnitName()).isEqualTo("MWZ unit");
        verify(userService).assignBranch(tenantId, user.getId(), mwanza.getId(), admin.userId());
    }

    @Test
    void staffAtARegionalOfficeHaveNoBranchOnTheirAccount() {
        UserResponse user = user(ApprovalStatus.APPROVED);

        service.createStaffProfile(new StaffProfileRequest(user.getId(), region.getId(), null, null, StaffFunction.SUPERVISOR), admin);

        verify(userService).assignBranch(tenantId, user.getId(), null, admin.userId());
    }

    @Test
    void transferWithCustomersNeedsASuccessorAndHandsThemOver() {
        StaffProfile officer = profile(mwanza, "Juma");
        StaffProfile successor = profile(mwanza, "Neema");
        when(customerService.countOpenByOfficer(tenantId, officer.getUserId())).thenReturn(4L);
        FieldAssignment assignment = new FieldAssignment();
        assignment.setValidFrom(LocalDate.now().minusMonths(2));
        when(fieldAssignmentRepository.findByTenantIdAndOfficerUserIdAndValidToIsNull(tenantId, officer.getUserId()))
                .thenReturn(List.of(assignment));

        assertThatThrownBy(() -> service.transferStaff(officer.getId(), new StaffTransferRequest(arusha.getId(), "Promotion", null), admin))
                .hasMessageContaining("looks after 4 customer(s)");
        verify(customerService, never()).reassignPortfolio(any(), any(), any(), any());

        when(customerService.reassignPortfolio(tenantId, officer.getUserId(), successor.getUserId(), admin.userId())).thenReturn(4);
        service.transferStaff(officer.getId(), new StaffTransferRequest(arusha.getId(), "Promotion", successor.getUserId()), admin);

        assertThat(officer.getOrgUnitId()).isEqualTo(arusha.getId());
        assertThat(assignment.getValidTo()).isEqualTo(LocalDate.now());
        ArgumentCaptor<StaffTransfer> transfer = ArgumentCaptor.forClass(StaffTransfer.class);
        verify(staffTransferRepository).save(transfer.capture());
        assertThat(transfer.getValue().getFromOrgUnitId()).isEqualTo(mwanza.getId());
        assertThat(transfer.getValue().getCustomersReassigned()).isEqualTo(4);
        verify(userService).assignBranch(tenantId, officer.getUserId(), arusha.getId(), admin.userId());
    }

    @Test
    void portfolioCannotGoToTheSameOfficerOrSomeoneWithoutAProfile() {
        StaffProfile officer = profile(mwanza, "Juma");
        UUID stranger = UUID.randomUUID();

        assertThatThrownBy(() -> service.transferPortfolio(
                new PortfolioTransferRequest(officer.getUserId(), officer.getUserId(), "x"), admin)).hasMessageContaining("different officer");
        assertThatThrownBy(() -> service.transferPortfolio(
                new PortfolioTransferRequest(officer.getUserId(), stranger, "x"), admin)).hasMessageContaining("no staff profile");
    }

    @Test
    void anOfficerWithCustomersCannotBeDeactivated() {
        StaffProfile officer = profile(mwanza, "Juma");
        when(customerService.countOpenByOfficer(tenantId, officer.getUserId())).thenReturn(2L);

        assertThatThrownBy(() -> service.updateStaffProfile(officer.getId(),
                new StaffUpdateRequest(null, null, StaffFunction.LOAN_OFFICER, StaffStatus.INACTIVE), admin))
                .hasMessageContaining("transfer the portfolio first");
        assertThat(officer.getStatus()).isEqualTo(StaffStatus.ACTIVE);
    }

    @Test
    void staffAreNotPlacedAtAVillageCentre() {
        UserResponse user = user(ApprovalStatus.APPROVED);
        OrgUnit centre = unit(OrgUnitType.CENTRE, "C1");

        assertThatThrownBy(() -> service.createStaffProfile(
                new StaffProfileRequest(user.getId(), centre.getId(), null, null, StaffFunction.LOAN_OFFICER), admin))
                .hasMessageContaining("field assignment");
    }

    private UserResponse user(ApprovalStatus status) {
        UserResponse u = new UserResponse();
        u.setId(UUID.randomUUID());
        u.setName("Juma Hassan");
        u.setApprovalStatus(status);
        when(userService.getUser(u.getId(), admin)).thenReturn(u);
        return u;
    }

    private StaffProfile profile(OrgUnit unit, String name) {
        StaffProfile p = new StaffProfile();
        p.setId(UUID.randomUUID());
        p.setTenantId(tenantId);
        p.setUserId(UUID.randomUUID());
        p.setOrgUnitId(unit.getId());
        p.setFullName(name);
        p.setStaffFunction(StaffFunction.LOAN_OFFICER);
        p.setStatus(StaffStatus.ACTIVE);
        when(staffProfileRepository.findByIdAndTenantId(p.getId(), tenantId)).thenReturn(Optional.of(p));
        when(staffProfileRepository.findByTenantIdAndUserId(tenantId, p.getUserId())).thenReturn(Optional.of(p));
        return p;
    }

    private OrgUnit unit(OrgUnitType type, String code) {
        OrgUnit u = new OrgUnit();
        u.setId(UUID.randomUUID());
        u.setTenantId(tenantId);
        u.setType(type);
        u.setCode(code);
        u.setName(code + " unit");
        u.setStatus(OrgUnitStatus.ACTIVE);
        when(orgUnitRepository.findByIdAndTenantId(u.getId(), tenantId)).thenReturn(Optional.of(u));
        return u;
    }
}
