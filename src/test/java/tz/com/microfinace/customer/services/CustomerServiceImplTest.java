package tz.com.microfinace.customer.services;

import afriUtils.responses.AfriException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.*;
import tz.com.microfinace.customer.entities.*;
import tz.com.microfinace.customer.repositories.CustomerChangeRequestRepository;
import tz.com.microfinace.customer.repositories.CustomerRepository;
import tz.com.microfinace.customer.repositories.CustomerStatusHistoryRepository;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomerServiceImplTest {
    @Mock CustomerRepository customerRepository;
    @Mock CustomerStatusHistoryRepository historyRepository;
    @Mock CustomerChangeRequestRepository changeRequestRepository;
    @Mock TenantService tenantService;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock OrgUnitDirectory orgUnitDirectory;
    List<CustomerClosureCheck> closureChecks = new ArrayList<>();
    CustomerServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext officer = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext manager = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");

    @BeforeEach
    void setUp() {
        service = new CustomerServiceImpl(customerRepository, historyRepository, changeRequestRepository, tenantService, eventPublisher, closureChecks, orgUnitDirectory);
        ReflectionTestUtils.setField(service, "minimumAge", 18);
        TenantResponse tenant = new TenantResponse();
        tenant.setCountryCode("TZ");
        when(tenantService.getTenant(tenantId)).thenReturn(tenant);
        when(customerRepository.save(any())).thenAnswer(inv -> {
            Customer c = inv.getArgument(0);
            if (c.getId() == null) c.setId(UUID.randomUUID());
            return c;
        });
        when(changeRequestRepository.save(any())).thenAnswer(inv -> {
            CustomerChangeRequest r = inv.getArgument(0);
            if (r.getId() == null) r.setId(UUID.randomUUID());
            return r;
        });
        when(customerRepository.findOpenByIdNumber(any(), any())).thenReturn(List.of());
        when(customerRepository.findOpenByPhoneOrEmail(any(), any(), any())).thenReturn(List.of());
    }

    @Test
    void refusesABranchThatIsNotAnActiveBranchOfTheInstitution() {
        CustomerRequest request = individual("Asha Juma", "1990-0101-11111-00001", "0712 000 001");
        UUID closedBranch = UUID.randomUUID();
        request.setBranchId(closedBranch);
        doThrow(new AfriException("Mwanza is closed")).when(orgUnitDirectory).requireOperatingUnit(tenantId, closedBranch);

        assertThatThrownBy(() -> service.createCustomer(request, officer)).hasMessageContaining("closed");
        verify(customerRepository, never()).save(any());
    }

    @Test
    void reassignsOnlyTheOfficersOpenCustomers() {
        UUID from = UUID.randomUUID(), to = UUID.randomUUID();
        Customer a = new Customer();
        a.setOfficerId(from);
        Customer b = new Customer();
        b.setOfficerId(from);
        when(customerRepository.findOpenByOfficer(tenantId, from)).thenReturn(List.of(a, b));

        assertThat(service.reassignPortfolio(tenantId, from, to, manager.userId())).isEqualTo(2);
        assertThat(List.of(a, b)).allSatisfy(c -> assertThat(c.getOfficerId()).isEqualTo(to));
    }

    @Test
    void onboardsAnIndividualAsPendingKycWithNormalisedIdentityAndANumber() {
        CustomerDetail created = service.createCustomer(individual("asha juma ".trim(), "1990-0101-11111-00001", "0712 000 001"), officer);

        assertThat(created.getStatus()).isEqualTo(CustomerStatus.PENDING_KYC);
        assertThat(created.getCustomerNo()).startsWith("CU-");
        assertThat(created.getDisplayName()).isEqualTo("Asha Juma");
        assertThat(created.getOfficerId()).isEqualTo(officer.userId());
        assertThat(created.getPhoneMasked()).isEqualTo("+2557** *** 001");
        assertThat(created.getIdNumberMasked()).isEqualTo("****0001");
        assertThat(created.getAddresses()).singleElement().satisfies(a -> assertThat(a.getPrimary()).isTrue());
        ArgumentCaptor<Customer> saved = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository).save(saved.capture());
        assertThat(saved.getValue().getPhone()).isEqualTo("+255712000001");
        assertThat(saved.getValue().getIdNumber()).isEqualTo("19900101111110000" + "1");
        assertThat(saved.getValue().getTenantId()).isEqualTo(tenantId);
        verify(historyRepository).save(argThat(h -> h.getToStatus() == CustomerStatus.PENDING_KYC));
        verify(eventPublisher).publishEvent(argThat((CustomerLifecycleEvent e) -> e.type() == CustomerLifecycleEvent.Type.CREATED));
    }

    @Test
    void sameIdNumberBlocksAndSamePhoneNeedsAJustification() {
        Customer existing = customer(CustomerType.INDIVIDUAL, CustomerStatus.ACTIVE);
        existing.setPhone("+255712000001"); // the new customer's phone, written locally as 0712000001
        when(customerRepository.findOpenByIdNumber(tenantId, "ID123")).thenReturn(List.of(existing));
        assertThatThrownBy(() -> service.createCustomer(individual("Asha", "id-123", "0712000001"), officer))
                .hasMessageContaining("Customer already exists: " + existing.getCustomerNo());

        when(customerRepository.findOpenByIdNumber(tenantId, "ID123")).thenReturn(List.of());
        when(customerRepository.findOpenByPhoneOrEmail(eq(tenantId), eq("+255712000001"), any())).thenReturn(List.of(existing));
        assertThatThrownBy(() -> service.createCustomer(individual("Asha", "id-123", "0712000001"), officer))
                .hasMessageContaining("Possible duplicate of " + existing.getCustomerNo() + " (same phone)");

        CustomerRequest justified = individual("Asha", "id-123", "0712000001");
        justified.setDuplicateJustification("Shared family phone");
        assertThat(service.createCustomer(justified, officer).getStatus()).isEqualTo(CustomerStatus.PENDING_KYC);
    }

    @Test
    void typeSpecificRulesAreEnforced() {
        CustomerRequest minor = individual("Juma", "ID9", "0712000002");
        minor.setDateOfBirth(LocalDate.now().minusYears(17));
        assertThatThrownBy(() -> service.createCustomer(minor, officer)).hasMessage("Customers must be at least 18 years old");

        CustomerRequest incomplete = new CustomerRequest();
        incomplete.setType(CustomerType.INDIVIDUAL);
        incomplete.setFirstName("Juma");
        assertThatThrownBy(() -> service.createCustomer(incomplete, officer))
                .hasMessage("Missing for a INDIVIDUAL customer: lastName, gender, dateOfBirth, idType, idNumber, phone");

        CustomerRequest business = new CustomerRequest();
        business.setType(CustomerType.BUSINESS);
        business.setBusinessName("Mama Ntilie Foods");
        business.setIdNumber("BRELA 12345");
        business.setPhone("0754000003");
        CustomerDetail created = service.createCustomer(business, officer);
        assertThat(created.getIdType()).isEqualTo(IdType.BUSINESS_REGISTRATION);
        assertThat(created.getDisplayName()).isEqualTo("Mama Ntilie Foods");
    }

    @Test
    void jointCustomerNeedsTwoOpenIndividualHoldersOfTheSameInstitution() {
        Customer a = customer(CustomerType.INDIVIDUAL, CustomerStatus.ACTIVE);
        Customer b = customer(CustomerType.INDIVIDUAL, CustomerStatus.PENDING_KYC);
        CustomerRequest joint = new CustomerRequest();
        joint.setType(CustomerType.JOINT);
        joint.setBusinessName("Asha & Juma");
        joint.setJointHolderIds(Set.of(a.getId()));
        assertThatThrownBy(() -> service.createCustomer(joint, officer)).hasMessage("A joint customer needs at least two holders");

        joint.setJointHolderIds(Set.of(a.getId(), b.getId()));
        when(customerRepository.findByIdInAndTenantId(Set.of(a.getId(), b.getId()), tenantId)).thenReturn(List.of(a));
        assertThatThrownBy(() -> service.createCustomer(joint, officer)).hasMessageContaining("Joint holders must be open individual customers");

        when(customerRepository.findByIdInAndTenantId(Set.of(a.getId(), b.getId()), tenantId)).thenReturn(List.of(a, b));
        assertThat(service.createCustomer(joint, officer).getJointHolders()).hasSize(2);
    }

    @Test
    void platformStaffCannotWorkWithCustomers() {
        AuthContext platform = new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN");
        assertThatThrownBy(() -> service.searchCustomers(null, null, null, org.springframework.data.domain.Pageable.unpaged(), platform))
                .hasMessageContaining("Customers belong to an institution");
    }

    @Test
    void identityChangeOfAnActiveCustomerWaitsForAnotherPersonsApproval() {
        Customer active = customer(CustomerType.INDIVIDUAL, CustomerStatus.ACTIVE);
        active.setActivatedAt(LocalDateTime.now().minusDays(10));
        when(customerRepository.findByIdAndTenantId(active.getId(), tenantId)).thenReturn(Optional.of(active));

        CustomerRequest update = individual("Asha", active.getIdNumber(), "0713999999"); // new phone
        update.setLastName(active.getLastName());
        CustomerUpdateResult result = service.updateCustomer(active.getId(), update, officer);

        assertThat(active.getPhone()).isEqualTo("+255712000009"); // unchanged until approved
        assertThat(result.getPendingChange().getChangeType()).isEqualTo(ChangeRequestType.SENSITIVE_UPDATE);
        assertThat(result.getPendingChange().getNewPhoneMasked()).isEqualTo("+2557** *** 999");

        ArgumentCaptor<CustomerChangeRequest> request = ArgumentCaptor.forClass(CustomerChangeRequest.class);
        verify(changeRequestRepository).save(request.capture());
        CustomerChangeRequest change = request.getValue();
        when(changeRequestRepository.findByIdAndTenantId(change.getId(), tenantId)).thenReturn(Optional.of(change));

        assertThatThrownBy(() -> service.approveChange(change.getId(), null, officer)).hasMessage("You cannot approve a change you made");
        service.approveChange(change.getId(), "Confirmed with customer", manager);
        assertThat(active.getPhone()).isEqualTo("+255713999999");
        verify(eventPublisher).publishEvent(argThat((CustomerLifecycleEvent e) -> e.type() == CustomerLifecycleEvent.Type.IDENTITY_CHANGED));
    }

    @Test
    void approvedBlockTakesEffectWithItsEndDateAndHistory() {
        Customer active = customer(CustomerType.INDIVIDUAL, CustomerStatus.ACTIVE);
        active.setActivatedAt(LocalDateTime.now());
        when(customerRepository.findByIdAndTenantId(active.getId(), tenantId)).thenReturn(Optional.of(active));
        LocalDate until = LocalDate.now().plusMonths(1);

        ChangeRequestResponse requested = service.requestStatusChange(active.getId(), new StatusChangeDto(CustomerStatus.BLOCKED, "Fraud investigation", until), officer);
        assertThat(active.getStatus()).isEqualTo(CustomerStatus.ACTIVE);
        CustomerChangeRequest change = lastSavedRequest();
        when(changeRequestRepository.findByIdAndTenantId(requested.getId(), tenantId)).thenReturn(Optional.of(change));
        service.approveChange(requested.getId(), null, manager);

        assertThat(active.getStatus()).isEqualTo(CustomerStatus.BLOCKED);
        assertThat(active.getStatusExpiresAt()).isEqualTo(until);
        verify(historyRepository).save(argThat(h -> h.getFromStatus() == CustomerStatus.ACTIVE && h.getToStatus() == CustomerStatus.BLOCKED
                && "Fraud investigation".equals(h.getReason()) && manager.userId().equals(h.getCreatedBy())));
    }

    @Test
    void invalidTransitionsAndUnrequestableStatusesAreRefused() {
        Customer pending = customer(CustomerType.INDIVIDUAL, CustomerStatus.PENDING_KYC);
        when(customerRepository.findByIdAndTenantId(pending.getId(), tenantId)).thenReturn(Optional.of(pending));
        assertThatThrownBy(() -> service.requestStatusChange(pending.getId(), new StatusChangeDto(CustomerStatus.ACTIVE, "x", null), officer))
                .hasMessage("A PENDING_KYC customer cannot become ACTIVE");
        assertThatThrownBy(() -> service.requestStatusChange(pending.getId(), new StatusChangeDto(CustomerStatus.DORMANT, "x", null), officer))
                .hasMessageContaining("cannot be requested");
        assertThatThrownBy(() -> service.requestStatusChange(pending.getId(), new StatusChangeDto(CustomerStatus.CLOSED, "x", LocalDate.now().plusDays(1)), officer))
                .hasMessage("Only a block can have an end date");
    }

    @Test
    void liftingABlockOnACustomerNeverActivatedReturnsToPendingKyc() {
        Customer blocked = customer(CustomerType.INDIVIDUAL, CustomerStatus.BLOCKED);
        when(customerRepository.findByIdAndTenantId(blocked.getId(), tenantId)).thenReturn(Optional.of(blocked));
        service.requestStatusChange(blocked.getId(), new StatusChangeDto(CustomerStatus.ACTIVE, "Cleared", null), officer);
        CustomerChangeRequest change = lastSavedRequest();
        when(changeRequestRepository.findByIdAndTenantId(change.getId(), tenantId)).thenReturn(Optional.of(change));
        service.approveChange(change.getId(), null, manager);
        assertThat(blocked.getStatus()).isEqualTo(CustomerStatus.PENDING_KYC);
    }

    @Test
    void anotherPackageCanVetoClosure() {
        Customer active = customer(CustomerType.INDIVIDUAL, CustomerStatus.ACTIVE);
        when(customerRepository.findByIdAndTenantId(active.getId(), tenantId)).thenReturn(Optional.of(active));
        closureChecks.add((tenant, customerId) -> Optional.of("Loan LN-000123 is still active"));
        assertThatThrownBy(() -> service.requestStatusChange(active.getId(), new StatusChangeDto(CustomerStatus.CLOSED, "Moved away", null), officer))
                .hasMessage("The customer cannot be closed: Loan LN-000123 is still active");
    }

    @Test
    void approvedMergeClosesTheDuplicateIntoTheSurvivor() {
        Customer duplicate = customer(CustomerType.INDIVIDUAL, CustomerStatus.PENDING_KYC);
        Customer survivor = customer(CustomerType.INDIVIDUAL, CustomerStatus.ACTIVE);
        when(customerRepository.findByIdAndTenantId(duplicate.getId(), tenantId)).thenReturn(Optional.of(duplicate));
        when(customerRepository.findByIdAndTenantId(survivor.getId(), tenantId)).thenReturn(Optional.of(survivor));

        assertThatThrownBy(() -> service.requestMerge(duplicate.getId(), new MergeDto(duplicate.getId(), "x"), officer))
                .hasMessage("A customer cannot be merged into itself");
        service.requestMerge(duplicate.getId(), new MergeDto(survivor.getId(), "Registered twice"), officer);
        CustomerChangeRequest change = lastSavedRequest();
        when(changeRequestRepository.findByIdAndTenantId(change.getId(), tenantId)).thenReturn(Optional.of(change));
        service.approveChange(change.getId(), null, manager);

        assertThat(duplicate.getStatus()).isEqualTo(CustomerStatus.CLOSED);
        assertThat(duplicate.getMergedIntoId()).isEqualTo(survivor.getId());
        verify(eventPublisher).publishEvent(argThat((CustomerLifecycleEvent e) ->
                e.type() == CustomerLifecycleEvent.Type.MERGED && survivor.getId().equals(e.survivorId())));
    }

    @Test
    void onlyOneOpenChangePerCustomer() {
        Customer active = customer(CustomerType.INDIVIDUAL, CustomerStatus.ACTIVE);
        when(customerRepository.findByIdAndTenantId(active.getId(), tenantId)).thenReturn(Optional.of(active));
        when(changeRequestRepository.existsByCustomerIdAndStatus(active.getId(), ChangeRequestStatus.PENDING_APPROVAL)).thenReturn(true);
        assertThatThrownBy(() -> service.requestStatusChange(active.getId(), new StatusChangeDto(CustomerStatus.BLOCKED, "x", null), officer))
                .hasMessage("A change for this customer is already waiting for approval");
    }

    @Test
    void kycApprovalActivatesAPendingCustomer() {
        Customer pending = customer(CustomerType.INDIVIDUAL, CustomerStatus.PENDING_KYC);
        when(customerRepository.findByIdAndTenantId(pending.getId(), tenantId)).thenReturn(Optional.of(pending));
        service.activateAfterKyc(tenantId, pending.getId(), manager.userId());
        assertThat(pending.getStatus()).isEqualTo(CustomerStatus.ACTIVE);
        assertThat(pending.isActivated()).isTrue();
        assertThat(pending.getKycStatus()).isEqualTo("APPROVED");
        assertThatThrownBy(() -> service.activateAfterKyc(tenantId, pending.getId(), manager.userId())).isInstanceOf(AfriException.class);
    }

    private CustomerChangeRequest lastSavedRequest() {
        ArgumentCaptor<CustomerChangeRequest> captor = ArgumentCaptor.forClass(CustomerChangeRequest.class);
        verify(changeRequestRepository, atLeastOnce()).save(captor.capture());
        return captor.getValue();
    }

    private Customer customer(CustomerType type, CustomerStatus status) {
        Customer c = new Customer();
        c.setId(UUID.randomUUID());
        c.setTenantId(tenantId);
        c.setType(type);
        c.setStatus(status);
        c.setCustomerNo("CU-261113-" + c.getId().toString().substring(0, 6).toUpperCase());
        c.setFirstName("Asha");
        c.setLastName("Juma");
        c.setDisplayName("Asha Juma");
        c.setGender(Gender.FEMALE);
        c.setDateOfBirth(LocalDate.of(1990, 1, 1));
        c.setIdType(IdType.NATIONAL_ID);
        c.setIdNumber("ID-" + c.getId().toString().substring(0, 8));
        c.setPhone("+255712000009");
        return c;
    }

    private static CustomerRequest individual(String firstName, String idNumber, String phone) {
        CustomerRequest r = new CustomerRequest();
        r.setType(CustomerType.INDIVIDUAL);
        r.setFirstName(firstName.substring(0, 1).toUpperCase() + firstName.substring(1).split(" ")[0]);
        r.setLastName(firstName.contains(" ") ? "Juma" : "Juma");
        r.setGender(Gender.FEMALE);
        r.setDateOfBirth(LocalDate.of(1990, 1, 1));
        r.setIdType(IdType.NATIONAL_ID);
        r.setIdNumber(idNumber);
        r.setPhone(phone);
        r.setAddresses(new ArrayList<>(List.of(new AddressDto(AddressType.RESIDENCE, "Plot 12", "Dar es Salaam", "Kinondoni",
                "Dar es Salaam", "TZ", null, null, false))));
        return r;
    }
}
