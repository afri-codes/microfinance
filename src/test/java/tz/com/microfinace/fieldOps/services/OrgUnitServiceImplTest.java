package tz.com.microfinace.fieldOps.services;

import afriUtils.responses.AfriException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.dto.*;
import tz.com.microfinace.fieldOps.entities.*;
import tz.com.microfinace.fieldOps.repositories.CommitteeRepository;
import tz.com.microfinace.fieldOps.repositories.FieldAssignmentRepository;
import tz.com.microfinace.fieldOps.repositories.OrgUnitRepository;
import tz.com.microfinace.fieldOps.repositories.StaffProfileRepository;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrgUnitServiceImplTest {
    @Mock OrgUnitRepository orgUnitRepository;
    @Mock StaffProfileRepository staffProfileRepository;
    @Mock FieldAssignmentRepository fieldAssignmentRepository;
    @Mock CommitteeRepository committeeRepository;
    @Mock TenantService tenantService;
    List<OrgUnitClosureCheck> closureChecks = new ArrayList<>();
    OrgUnitServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext maker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext checker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, OrgUnit> units = new HashMap<>();
    private OrgUnit head;

    @BeforeEach
    void setUp() {
        service = new OrgUnitServiceImpl(orgUnitRepository, staffProfileRepository, fieldAssignmentRepository, committeeRepository,
                tenantService, closureChecks);
        when(orgUnitRepository.save(any())).thenAnswer(inv -> {
            OrgUnit u = inv.getArgument(0);
            if (u.getId() == null) u.setId(UUID.randomUUID());
            units.put(u.getId(), u);
            return u;
        });
        when(orgUnitRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(units.get(inv.getArgument(0))));
        when(orgUnitRepository.findSubtree(eq(tenantId), anyString())).thenAnswer(inv -> units.values().stream()
                .filter(u -> u.getPath().startsWith(inv.getArgument(1))).toList());
        when(orgUnitRepository.existsByTenantIdAndType(tenantId, OrgUnitType.HEAD_OFFICE)).thenReturn(true);
        when(fieldAssignmentRepository.findByTenantIdAndOrgUnitIdAndValidToIsNull(any(), any())).thenReturn(List.of());
        head = unit(OrgUnitType.HEAD_OFFICE, null, "HO");
    }

    @Test
    void createsTheHeadOfficeOnceWithTheTenantsNameAndCurrency() {
        when(orgUnitRepository.existsByTenantIdAndType(tenantId, OrgUnitType.HEAD_OFFICE)).thenReturn(false);
        TenantResponse tenant = new TenantResponse();
        tenant.setLegalName("Mwanga Microfinance");
        tenant.setCountryCode("TZ");
        when(tenantService.getTenant(tenantId)).thenReturn(tenant);
        when(tenantService.getSettings(tenantId)).thenReturn(new TenantSettingsDto("TZS", null, null, null, null));

        service.ensureHeadOffice(tenantId, maker.userId());

        OrgUnit created = units.values().stream().filter(u -> u != head && u.getType() == OrgUnitType.HEAD_OFFICE).findFirst().orElseThrow();
        assertThat(created.getName()).isEqualTo("Mwanga Microfinance Head Office");
        assertThat(created.getCode()).isEqualTo("HO");
        assertThat(created.getCurrency()).isEqualTo("TZS");
        assertThat(created.getPath()).isEqualTo("/" + created.getId() + "/");
    }

    @Test
    void placesABranchUnderARegionWithItsPathAndRefusesWrongParents() {
        OrgUnit region = unit(OrgUnitType.REGION, head, "LAKE");

        OrgUnitResponse branch = service.createUnit(request(OrgUnitType.BRANCH, region.getId(), "mwz"), maker);

        assertThat(branch.getCode()).isEqualTo("MWZ");
        assertThat(units.get(branch.getId()).getPath()).isEqualTo(region.getPath() + branch.getId() + "/");
        assertThatThrownBy(() -> service.createUnit(request(OrgUnitType.SERVICE_CENTRE, region.getId(), "SC1"), maker))
                .hasMessageContaining("cannot be placed under a REGION");
        assertThatThrownBy(() -> service.createUnit(request(OrgUnitType.HEAD_OFFICE, null, "HO2"), maker))
                .hasMessageContaining("created with the institution");
    }

    @Test
    void refusesADuplicateCode() {
        when(orgUnitRepository.existsByTenantIdAndCodeIgnoreCase(tenantId, "MWZ")).thenReturn(true);

        assertThatThrownBy(() -> service.createUnit(request(OrgUnitType.BRANCH, head.getId(), "mwz"), maker))
                .hasMessageContaining("already used");
    }

    @Test
    void movesAUnitWithItsSubtreeButNeverUnderItself() {
        OrgUnit lake = unit(OrgUnitType.REGION, head, "LAKE");
        OrgUnit coast = unit(OrgUnitType.REGION, head, "COAST");
        OrgUnit branch = unit(OrgUnitType.BRANCH, lake, "MWZ");
        OrgUnit centre = unit(OrgUnitType.CENTRE, branch, "C1");

        service.moveUnit(branch.getId(), new MoveRequest(coast.getId(), "Restructure"), maker);

        assertThat(branch.getParentId()).isEqualTo(coast.getId());
        assertThat(branch.getPath()).isEqualTo(coast.getPath() + branch.getId() + "/");
        assertThat(centre.getPath()).isEqualTo(branch.getPath() + centre.getId() + "/");
        OrgUnit subRegion = unit(OrgUnitType.REGION, lake, "LAKE-N");
        assertThatThrownBy(() -> service.moveUnit(lake.getId(), new MoveRequest(subRegion.getId(), "x"), maker))
                .hasMessageContaining("under itself");
    }

    @Test
    void cashLimitAppliesOnlyWhenADifferentUserApproves() {
        OrgUnit branch = unit(OrgUnitType.BRANCH, head, "MWZ");
        branch.setCurrency("TZS");

        service.requestCashLimit(branch.getId(), new CashLimitRequest(new BigDecimal("5000000"), "TZS", "Harvest season"), maker);
        assertThat(branch.getCashLimit()).isNull();
        assertThatThrownBy(() -> service.approveCashLimit(branch.getId(), maker)).hasMessage("You cannot approve a change you made");

        service.approveCashLimit(branch.getId(), checker);

        assertThat(branch.getCashLimit()).isEqualByComparingTo("5000000");
        assertThat(branch.getPendingCashLimit()).isNull();
        assertThatThrownBy(() -> service.approveCashLimit(branch.getId(), checker)).hasMessageContaining("No cash limit change");
    }

    @Test
    void closureIsBlockedByChildUnitsStaffAndOtherPackages() {
        OrgUnit branch = unit(OrgUnitType.BRANCH, head, "MWZ");
        when(orgUnitRepository.existsByTenantIdAndParentIdAndStatus(tenantId, branch.getId(), OrgUnitStatus.ACTIVE)).thenReturn(true);
        when(staffProfileRepository.existsByTenantIdAndOrgUnitIdAndStatus(tenantId, branch.getId(), StaffStatus.ACTIVE)).thenReturn(true);
        closureChecks.add((t, u) -> Optional.of("3 open customer(s) are still served there"));

        assertThatThrownBy(() -> service.closeUnit(branch.getId(), new ReasonDto("Merged"), maker))
                .hasMessageContaining("units under it").hasMessageContaining("staff").hasMessageContaining("3 open customer(s)");
        assertThat(branch.getStatus()).isEqualTo(OrgUnitStatus.ACTIVE);
    }

    @Test
    void closesAnEmptyBranchButNeverTheHeadOffice() {
        OrgUnit branch = unit(OrgUnitType.BRANCH, head, "MWZ");

        service.closeUnit(branch.getId(), new ReasonDto("Merged into Mwanza Central"), maker);

        assertThat(branch.getStatus()).isEqualTo(OrgUnitStatus.CLOSED);
        assertThat(branch.getClosedBy()).isEqualTo(maker.userId());
        assertThatThrownBy(() -> service.closeUnit(head.getId(), new ReasonDto("x"), maker)).hasMessageContaining("head office");
        assertThatThrownBy(() -> service.createUnit(request(OrgUnitType.SERVICE_CENTRE, branch.getId(), "SC1"), maker))
                .hasMessageContaining("closed");
    }

    @Test
    void anotherInstitutionsUnitIsNotFoundAndPlatformStaffHaveNoUnits() {
        OrgUnit branch = unit(OrgUnitType.BRANCH, head, "MWZ");
        AuthContext other = new AuthContext(UUID.randomUUID(), UUID.randomUUID(), null, "ADMIN");

        assertThatThrownBy(() -> service.getUnit(branch.getId(), other)).isInstanceOf(AfriException.class).hasMessage("Unit not found");
        assertThatThrownBy(() -> service.getTree(new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN")))
                .hasMessageContaining("institution");
    }

    @Test
    void treeNestsUnitsUnderTheirParents() {
        OrgUnit region = unit(OrgUnitType.REGION, head, "LAKE");
        OrgUnit branch = unit(OrgUnitType.BRANCH, region, "MWZ");
        when(orgUnitRepository.findByTenantIdOrderByPath(tenantId)).thenReturn(List.of(head, region, branch));

        List<OrgUnitResponse> tree = service.getTree(maker);

        assertThat(tree).singleElement().satisfies(root -> {
            assertThat(root.getCode()).isEqualTo("HO");
            assertThat(root.getChildren()).singleElement().satisfies(r ->
                    assertThat(r.getChildren()).extracting(OrgUnitResponse::getCode).containsExactly("MWZ"));
        });
    }

    private OrgUnit unit(OrgUnitType type, OrgUnit parent, String code) {
        OrgUnit u = new OrgUnit();
        u.setId(UUID.randomUUID());
        u.setTenantId(tenantId);
        u.setType(type);
        u.setCode(code);
        u.setName(code + " unit");
        u.setStatus(OrgUnitStatus.ACTIVE);
        u.setParentId(parent == null ? null : parent.getId());
        u.setPath((parent == null ? "/" : parent.getPath()) + u.getId() + "/");
        units.put(u.getId(), u);
        return u;
    }

    private static OrgUnitRequest request(OrgUnitType type, UUID parentId, String code) {
        OrgUnitRequest r = new OrgUnitRequest();
        r.setType(type);
        r.setParentId(parentId);
        r.setCode(code);
        r.setName(code + " branch");
        return r;
    }
}
