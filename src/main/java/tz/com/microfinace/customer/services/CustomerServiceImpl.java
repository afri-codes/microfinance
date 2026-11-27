package tz.com.microfinace.customer.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.*;
import tz.com.microfinace.customer.entities.*;
import tz.com.microfinace.customer.repositories.CustomerChangeRequestRepository;
import tz.com.microfinace.customer.repositories.CustomerRepository;
import tz.com.microfinace.customer.repositories.CustomerStatusHistoryRepository;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.*;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
public class CustomerServiceImpl implements CustomerService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.common.PlanAllowance planAllowance;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private List<OnboardingScreen> onboardingScreens = List.of();

    /** Statuses that can be requested, and the statuses each can be reached from (BP-11). */
    private static final Map<CustomerStatus, Set<CustomerStatus>> ALLOWED_FROM = Map.of(
            CustomerStatus.BLOCKED, EnumSet.of(CustomerStatus.PENDING_KYC, CustomerStatus.ACTIVE, CustomerStatus.DORMANT),
            CustomerStatus.BLACKLISTED, EnumSet.of(CustomerStatus.PENDING_KYC, CustomerStatus.ACTIVE, CustomerStatus.DORMANT, CustomerStatus.BLOCKED),
            CustomerStatus.ACTIVE, EnumSet.of(CustomerStatus.BLOCKED, CustomerStatus.BLACKLISTED),
            CustomerStatus.DECEASED, EnumSet.complementOf(EnumSet.of(CustomerStatus.DECEASED, CustomerStatus.CLOSED)),
            CustomerStatus.CLOSED, EnumSet.complementOf(EnumSet.of(CustomerStatus.CLOSED)));

    private final CustomerRepository customerRepository;
    private final CustomerStatusHistoryRepository historyRepository;
    private final CustomerChangeRequestRepository changeRequestRepository;
    private final TenantService tenantService;
    private final ApplicationEventPublisher eventPublisher;
    private final List<CustomerClosureCheck> closureChecks;
    private final OrgUnitDirectory orgUnitDirectory;

    @Value("${customer.minimum-age:18}")
    private int minimumAge;

    @Override
    @Transactional
    public CustomerDetail createCustomer(CustomerRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (planAllowance != null) planAllowance.requireRoom(tenantId, tz.com.microfinace.common.PlanAllowance.Resource.CLIENTS, 1); // BP-02
        Customer customer = new Customer();
        customer.setTenantId(tenantId);
        customer.setType(request.getType());
        customer.setStatus(CustomerStatus.PENDING_KYC);
        customer.setCreatedChannel(request.getCreatedChannel() == null ? OnboardingChannel.BRANCH : request.getCreatedChannel());
        applyIdentity(customer, identityOf(request, tenantId));
        validateForType(customer, request, tenantId);
        checkBranch(tenantId, request.getBranchId());
        checkDuplicatesBeforeSave(customer, request.getDuplicateJustification(), null);
        for (OnboardingScreen screen : onboardingScreens) {
            screen.check(tenantId, customer.getIdNumberIndex(), customer.getPhoneIndex(), customer.getDisplayName(), ctx.userId()); // BP-39
        }
        CustomerMapper.applyProfile(customer, request);
        if (request.getOfficerId() == null) {
            customer.setOfficerId(ctx.userId()); // the onboarding officer becomes the relationship officer
        }
        customer.setDuplicateJustification(blankToNull(request.getDuplicateJustification()));
        customer.setCustomerNo(DocumentNumbers.next("CU", no -> customerRepository.existsByTenantIdAndCustomerNo(tenantId, no)));
        customer.setCreatedBy(ctx.userId());
        customer = customerRepository.save(customer);
        recordStatus(customer, null, CustomerStatus.PENDING_KYC, "Customer onboarded", ctx.userId());
        log.info("Customer {} created by {}", customer.getCustomerNo(), ctx.userId());
        publish(CustomerLifecycleEvent.Type.CREATED, customer, null, ctx.userId());
        return detail(customer);
    }

    @Override
    @Transactional
    public CustomerDetail importCustomer(UUID tenantId, CustomerRequest request, UUID actorId) {
        Customer customer = new Customer();
        customer.setTenantId(tenantId);
        customer.setType(request.getType());
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedChannel(OnboardingChannel.MIGRATION);
        applyIdentity(customer, identityOf(request, tenantId));
        validateForType(customer, request, tenantId);
        checkBranch(tenantId, request.getBranchId());
        checkDuplicatesBeforeSave(customer, request.getDuplicateJustification(), null);
        CustomerMapper.applyProfile(customer, request);
        if (customer.getOfficerId() == null) {
            customer.setOfficerId(actorId);
        }
        customer.setDuplicateJustification(blankToNull(request.getDuplicateJustification()));
        customer.setCustomerNo(DocumentNumbers.next("CU", no -> customerRepository.existsByTenantIdAndCustomerNo(tenantId, no)));
        customer.setActivatedAt(LocalDateTime.now());
        customer.setCreatedBy(actorId);
        customer = customerRepository.save(customer);
        recordStatus(customer, null, CustomerStatus.ACTIVE, "Migrated from the legacy system", actorId);
        publish(CustomerLifecycleEvent.Type.CREATED, customer, null, actorId);
        return detail(customer);
    }

    @Override
    @Transactional(readOnly = true)
    public LocalDate closedOn(UUID tenantId, UUID customerId) {
        Customer c = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
        if (c.getStatus() != CustomerStatus.CLOSED) return null;
        // the move into CLOSED, not later entries such as the erasure note
        return historyRepository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .filter(h -> h.getToStatus() == CustomerStatus.CLOSED && h.getFromStatus() != CustomerStatus.CLOSED).findFirst()
                .map(h -> h.getCreatedAt().toLocalDate()).orElse(c.getUpdatedAt() == null ? LocalDate.now() : c.getUpdatedAt().toLocalDate());
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> closedNotErased(UUID tenantId) {
        return customerRepository.findClosedNotErased(tenantId);
    }

    @Override
    @Transactional
    public void eraseCustomer(UUID tenantId, UUID customerId, String reason, UUID actorId) {
        Customer c = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
        if (c.getErasedAt() != null) return;
        c.pseudonymise(LocalDateTime.now());
        c.setUpdatedBy(actorId);
        customerRepository.save(c);
        recordStatus(c, c.getStatus(), c.getStatus(), "Personal data erased: " + reason, actorId);
        log.info("Personal data of customer {} erased ({})", c.getCustomerNo(), reason);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DuplicateMatch> checkDuplicates(DuplicateCheckRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Identity probe = new Identity(null, null, null, null, null, null, normalizeId(request.getIdNumber()),
                PhoneNumbers.normalize(request.getPhone(), country(tenantId)));
        return findDuplicates(tenantId, probe, request.getEmail(), null);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CustomerSummary> searchCustomers(String q, CustomerStatus status, UUID branchId, Pageable pageable, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        String query = blankToNull(q == null ? null : q.trim());
        String phone = null;
        if (query != null && query.matches("[+0-9 ]{9,20}")) {
            try {
                phone = PhoneNumbers.normalize(query, country(tenantId));
            } catch (AfriException ignored) {
                // not a phone number; search the other fields only
            }
        }
        String idIndex = query == null ? null : Customer.blindIndex(tenantId, "idNumber", normalizeId(query));
        List<String> nameTokens = query == null ? List.of() : Customer.nameQueryIndexes(tenantId, query);
        return customerRepository.search(tenantId, query, idIndex, Customer.blindIndex(tenantId, "phone", phone),
                        nameTokens.isEmpty() ? List.of("-") : nameTokens, nameTokens.size(), status, branchId, pageable)
                .map(CustomerSummary::from);
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerDetail getCustomer(UUID customerId, AuthContext ctx) {
        return detail(find(customerId, ctx));
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerPii getPii(UUID customerId, AuthContext ctx) {
        Customer c = find(customerId, ctx);
        // Viewing unmasked personal data is a sensitive action (MF-DEV-06 section 4.2)
        log.info("User {} viewed personal data of customer {}", ctx.userId(), c.getCustomerNo());
        return new CustomerPii(c.getId(), c.getIdType(), c.getIdNumber(), c.getPhone(), c.getEmail(), c.getDateOfBirth());
    }

    @Override
    @Transactional
    public CustomerUpdateResult updateCustomer(UUID customerId, CustomerRequest request, AuthContext ctx) {
        Customer customer = find(customerId, ctx);
        requireOpen(customer);
        if (request.getType() != customer.getType()) {
            throw new AfriException("The customer type cannot be changed", ResponseEnum.VALIDATION_ERROR);
        }
        if (!Objects.equals(request.getBranchId(), customer.getBranchId())) {
            checkBranch(customer.getTenantId(), request.getBranchId());
        }
        Identity current = Identity.of(customer);
        Identity requested = identityOf(request, customer.getTenantId());
        CustomerChangeRequest pending = null;
        Customer probe = copyWithIdentity(customer, requested);
        validateForType(probe, request, customer.getTenantId());
        if (!requested.equals(current)) {
            if (customer.isActivated()) {
                // Identity data of a live customer changes only with a second person's approval (BP-07 controls)
                pending = openSensitiveUpdate(customer, current, requested, ctx);
            } else {
                checkDuplicatesBeforeSave(probe, request.getDuplicateJustification(), customer.getId());
                applyIdentity(customer, requested);
            }
        }
        if (customer.getType() == CustomerType.JOINT) {
            customer.setJointHolders(probe.getJointHolders());
        }
        CustomerMapper.applyProfile(customer, request);
        customer.setUpdatedBy(ctx.userId());
        customerRepository.save(customer);
        return new CustomerUpdateResult(detail(customer), pending == null ? null : ChangeRequestResponse.from(pending));
    }

    @Override
    @Transactional
    public ChangeRequestResponse requestStatusChange(UUID customerId, StatusChangeDto request, AuthContext ctx) {
        Customer customer = find(customerId, ctx);
        CustomerStatus target = request.getStatus();
        Set<CustomerStatus> from = ALLOWED_FROM.get(target);
        if (from == null) {
            throw new AfriException("Status " + target + " cannot be requested; use BLOCKED, BLACKLISTED, ACTIVE, DECEASED or CLOSED",
                    ResponseEnum.VALIDATION_ERROR);
        }
        if (!from.contains(customer.getStatus())) {
            throw new AfriException("A " + customer.getStatus() + " customer cannot become " + target, ResponseEnum.VALIDATION_ERROR);
        }
        if (request.getExpiresAt() != null && target != CustomerStatus.BLOCKED) {
            throw new AfriException("Only a block can have an end date", ResponseEnum.VALIDATION_ERROR);
        }
        if (target == CustomerStatus.CLOSED) {
            requireClosable(customer); // fail early; checked again at approval
        }
        CustomerChangeRequest change = newRequest(customer, ChangeRequestType.STATUS_CHANGE, request.getReason(), ctx);
        change.setRequestedStatus(target);
        change.setStatusExpiresAt(request.getExpiresAt());
        return ChangeRequestResponse.from(changeRequestRepository.save(change));
    }

    @Override
    @Transactional
    public ChangeRequestResponse requestMerge(UUID customerId, MergeDto request, AuthContext ctx) {
        Customer duplicate = find(customerId, ctx);
        Customer survivor = find(request.getSurvivorId(), ctx);
        validateMerge(duplicate, survivor);
        CustomerChangeRequest change = newRequest(duplicate, ChangeRequestType.MERGE, request.getReason(), ctx);
        change.setSurvivorId(survivor.getId());
        return ChangeRequestResponse.from(changeRequestRepository.save(change));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ChangeRequestResponse> getChangeRequests(ChangeRequestStatus status, Pageable pageable, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Page<CustomerChangeRequest> page = status == null ? changeRequestRepository.findByTenantId(tenantId, pageable)
                : changeRequestRepository.findByTenantIdAndStatus(tenantId, status, pageable);
        return page.map(ChangeRequestResponse::from);
    }

    @Override
    @Transactional
    public ChangeRequestResponse approveChange(UUID requestId, String comment, AuthContext ctx) {
        CustomerChangeRequest change = findRequest(requestId, ctx);
        change.decide(ctx.userId(), true, comment, LocalDateTime.now());
        Customer customer = find(change.getCustomerId(), ctx);
        switch (change.getChangeType()) {
            case STATUS_CHANGE -> applyStatusChange(customer, change, ctx);
            case SENSITIVE_UPDATE -> applySensitiveUpdate(customer, change, ctx);
            case MERGE -> applyMerge(customer, change, ctx);
        }
        log.info("Customer change {} ({}) on {} approved by {}", requestId, change.getChangeType(), customer.getCustomerNo(), ctx.userId());
        return ChangeRequestResponse.from(changeRequestRepository.save(change));
    }

    @Override
    @Transactional
    public ChangeRequestResponse rejectChange(UUID requestId, String comment, AuthContext ctx) {
        CustomerChangeRequest change = findRequest(requestId, ctx);
        change.decide(ctx.userId(), false, comment, LocalDateTime.now());
        return ChangeRequestResponse.from(changeRequestRepository.save(change));
    }

    @Override
    @Transactional
    public void activateAfterKyc(UUID tenantId, UUID customerId, UUID approverId) {
        Customer customer = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
        if (customer.getStatus() != CustomerStatus.PENDING_KYC) {
            throw new AfriException("Only a PENDING_KYC customer can be activated; this one is " + customer.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        customer.setKycStatus("APPROVED");
        customer.setActivatedAt(LocalDateTime.now());
        changeStatus(customer, CustomerStatus.ACTIVE, "KYC approved", approverId);
        publish(CustomerLifecycleEvent.Type.ACTIVATED, customer, null, approverId);
    }

    @Override
    @Transactional(readOnly = true)
    public ProfileCompleteness.Score completeness(UUID tenantId, UUID customerId) {
        return ProfileCompleteness.of(customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND)));
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerKycView getForKyc(UUID tenantId, UUID customerId) {
        Customer c = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
        return new CustomerKycView(c.getId(), c.getTenantId(), c.getCustomerNo(), c.getType(), c.getStatus(), c.getDisplayName(),
                c.getFirstName(), c.getMiddleName(), c.getLastName(), c.getBusinessName(), c.getDateOfBirth(), c.getIdType(),
                c.getIdNumber(), c.getPhone(), c.getCreatedChannel(), c.getCreatedBy(),
                c.getJointHolders().stream().map(Customer::getId).collect(java.util.stream.Collectors.toSet()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> idByNumber(UUID tenantId, String customerNo) {
        return customerRepository.findByTenantIdAndCustomerNo(tenantId, customerNo.trim().toUpperCase(Locale.ROOT)).map(Customer::getId);
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerContactView getContact(UUID tenantId, UUID customerId) {
        Customer c = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
        return new CustomerContactView(c.getId(), c.getCustomerNo(), c.getDisplayName(), c.getFirstName(), c.getPhone(), c.getEmail(),
                c.getPreferredLanguage(), c.getStatus());
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerProductView getForProducts(UUID tenantId, UUID customerId) {
        Customer c = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
        return new CustomerProductView(c.getId(), c.getTenantId(), c.getCustomerNo(), c.getDisplayName(), c.getType(), c.getStatus(),
                c.getSegment(), c.getDateOfBirth(), c.getBranchId(), c.getOfficerId(),
                c.getJointHolders().stream().map(Customer::getId).collect(java.util.stream.Collectors.toSet()));
    }

    @Override
    @Transactional
    public void updateKycStatus(UUID tenantId, UUID customerId, String kycStatus) {
        Customer c = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
        c.setKycStatus(kycStatus);
        customerRepository.save(c);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UUID> getOpenCustomerIds(UUID tenantId, Pageable pageable) {
        return customerRepository.findOpenIds(tenantId, pageable);
    }

    // ---- status, merge and identity changes ----

    private void applyStatusChange(Customer customer, CustomerChangeRequest change, AuthContext ctx) {
        CustomerStatus target = change.getRequestedStatus();
        if (!ALLOWED_FROM.get(target).contains(customer.getStatus())) {
            throw new AfriException("The customer is now " + customer.getStatus() + " and cannot become " + target, ResponseEnum.VALIDATION_ERROR);
        }
        if (target == CustomerStatus.CLOSED) {
            requireClosable(customer);
        }
        // Lifting a block before KYC was ever approved returns the customer to PENDING_KYC, not ACTIVE
        if (target == CustomerStatus.ACTIVE && !customer.isActivated()) {
            target = CustomerStatus.PENDING_KYC;
        }
        customer.setStatusExpiresAt(target == CustomerStatus.BLOCKED ? change.getStatusExpiresAt() : null);
        changeStatus(customer, target, change.getReason(), ctx.userId());
        publish(CustomerLifecycleEvent.Type.STATUS_CHANGED, customer, null, ctx.userId());
    }

    private void applyMerge(Customer duplicate, CustomerChangeRequest change, AuthContext ctx) {
        Customer survivor = find(change.getSurvivorId(), ctx);
        validateMerge(duplicate, survivor);
        duplicate.setMergedIntoId(survivor.getId());
        changeStatus(duplicate, CustomerStatus.CLOSED, "Merged into " + survivor.getCustomerNo() + ": " + change.getReason(), ctx.userId());
        publish(CustomerLifecycleEvent.Type.MERGED, duplicate, survivor.getId(), ctx.userId());
    }

    private CustomerChangeRequest openSensitiveUpdate(Customer customer, Identity current, Identity requested, AuthContext ctx) {
        Customer probe = copyWithIdentity(customer, requested);
        checkDuplicatesBeforeSave(probe, "Identity change of an existing customer", customer.getId());
        CustomerChangeRequest change = newRequest(customer, ChangeRequestType.SENSITIVE_UPDATE, "Identity data change", ctx);
        change.setNewFirstName(changed(current.firstName(), requested.firstName()));
        change.setNewMiddleName(changed(current.middleName(), requested.middleName()));
        change.setNewLastName(changed(current.lastName(), requested.lastName()));
        change.setNewBusinessName(changed(current.businessName(), requested.businessName()));
        change.setNewDateOfBirth(Objects.equals(current.dateOfBirth(), requested.dateOfBirth()) ? null : requested.dateOfBirth());
        change.setNewIdType(current.idType() == requested.idType() ? null : requested.idType());
        change.setNewIdNumber(changed(current.idNumber(), requested.idNumber()));
        change.setNewPhone(changed(current.phone(), requested.phone()));
        return changeRequestRepository.save(change);
    }

    private void applySensitiveUpdate(Customer customer, CustomerChangeRequest change, AuthContext ctx) {
        Identity current = Identity.of(customer);
        Identity next = new Identity(
                orElse(change.getNewFirstName(), current.firstName()), orElse(change.getNewMiddleName(), current.middleName()),
                orElse(change.getNewLastName(), current.lastName()), orElse(change.getNewBusinessName(), current.businessName()),
                change.getNewDateOfBirth() != null ? change.getNewDateOfBirth() : current.dateOfBirth(),
                change.getNewIdType() != null ? change.getNewIdType() : current.idType(),
                orElse(change.getNewIdNumber(), current.idNumber()), orElse(change.getNewPhone(), current.phone()));
        // Another customer may have taken the ID since the request was made
        checkDuplicatesBeforeSave(copyWithIdentity(customer, next), "Approved identity change", customer.getId());
        applyIdentity(customer, next);
        customer.setUpdatedBy(ctx.userId());
        customerRepository.save(customer);
        publish(CustomerLifecycleEvent.Type.IDENTITY_CHANGED, customer, null, ctx.userId());
    }

    private void validateMerge(Customer duplicate, Customer survivor) {
        if (duplicate.getId().equals(survivor.getId())) {
            throw new AfriException("A customer cannot be merged into itself", ResponseEnum.VALIDATION_ERROR);
        }
        if (!duplicate.isOpen() || !survivor.isOpen()) {
            throw new AfriException("Both customers must be open to merge", ResponseEnum.VALIDATION_ERROR);
        }
        if (duplicate.getType() != survivor.getType()) {
            throw new AfriException("Only customers of the same type can be merged", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private void requireClosable(Customer customer) {
        for (CustomerClosureCheck check : closureChecks) {
            Optional<String> reason = check.blockingReason(customer.getTenantId(), customer.getId());
            if (reason.isPresent()) {
                throw new AfriException("The customer cannot be closed: " + reason.get(), ResponseEnum.VALIDATION_ERROR);
            }
        }
    }

    private void changeStatus(Customer customer, CustomerStatus target, String reason, UUID actorId) {
        CustomerStatus from = customer.getStatus();
        customer.setStatus(target);
        customer.setStatusReason(reason);
        customer.setUpdatedBy(actorId);
        customerRepository.save(customer);
        recordStatus(customer, from, target, reason, actorId);
        log.info("Customer {} {} -> {}", customer.getCustomerNo(), from, target);
    }

    private void recordStatus(Customer customer, CustomerStatus from, CustomerStatus to, String reason, UUID actorId) {
        CustomerStatusHistory history = new CustomerStatusHistory(customer.getId(), from, to, reason);
        history.setCreatedBy(actorId);
        historyRepository.save(history);
    }

    private CustomerChangeRequest newRequest(Customer customer, ChangeRequestType type, String reason, AuthContext ctx) {
        if (changeRequestRepository.existsByCustomerIdAndStatus(customer.getId(), ChangeRequestStatus.PENDING_APPROVAL)) {
            throw new AfriException("A change for this customer is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        CustomerChangeRequest change = new CustomerChangeRequest();
        change.setTenantId(customer.getTenantId());
        change.setCustomerId(customer.getId());
        change.setChangeType(type);
        change.setReason(reason);
        change.setStatus(ChangeRequestStatus.PENDING_APPROVAL);
        change.setCreatedBy(ctx.userId());
        log.info("{} requested for customer {} by {}", type, customer.getCustomerNo(), ctx.userId());
        return change;
    }

    // ---- identity, validation and duplicates ----

    /** Identity data: these fields of an active customer only change with approval. */
    record Identity(String firstName, String middleName, String lastName, String businessName, LocalDate dateOfBirth,
                    IdType idType, String idNumber, String phone) {
        static Identity of(Customer c) {
            return new Identity(c.getFirstName(), c.getMiddleName(), c.getLastName(), c.getBusinessName(), c.getDateOfBirth(),
                    c.getIdType(), c.getIdNumber(), c.getPhone());
        }
    }

    private Identity identityOf(CustomerRequest r, UUID tenantId) {
        return new Identity(trimToNull(r.getFirstName()), trimToNull(r.getMiddleName()), trimToNull(r.getLastName()),
                trimToNull(r.getBusinessName()), r.getDateOfBirth(), r.getIdType(), normalizeId(r.getIdNumber()),
                PhoneNumbers.normalize(r.getPhone(), country(tenantId)));
    }

    private static void applyIdentity(Customer c, Identity i) {
        c.setFirstName(i.firstName());
        c.setMiddleName(i.middleName());
        c.setLastName(i.lastName());
        c.setBusinessName(i.businessName());
        c.setDateOfBirth(i.dateOfBirth());
        c.setIdType(i.idType());
        c.setIdNumber(i.idNumber());
        c.setPhone(i.phone());
        c.setDisplayName(displayName(c));
    }

    private static Customer copyWithIdentity(Customer source, Identity identity) {
        Customer probe = new Customer();
        probe.setId(source.getId());
        probe.setTenantId(source.getTenantId());
        probe.setType(source.getType());
        probe.setEmail(source.getEmail());
        probe.setJointHolders(source.getJointHolders());
        applyIdentity(probe, identity);
        return probe;
    }

    private void validateForType(Customer c, CustomerRequest r, UUID tenantId) {
        List<String> missing = new ArrayList<>();
        switch (c.getType()) {
            case INDIVIDUAL -> {
                if (c.getFirstName() == null) missing.add("firstName");
                if (c.getLastName() == null) missing.add("lastName");
                if (r.getGender() == null) missing.add("gender");
                if (c.getDateOfBirth() == null) missing.add("dateOfBirth");
                if (c.getIdType() == null) missing.add("idType");
                if (c.getIdNumber() == null) missing.add("idNumber");
                if (c.getPhone() == null) missing.add("phone");
                if (c.getDateOfBirth() != null && Period.between(c.getDateOfBirth(), LocalDate.now()).getYears() < minimumAge) {
                    throw new AfriException("Customers must be at least " + minimumAge + " years old", ResponseEnum.VALIDATION_ERROR);
                }
            }
            case BUSINESS -> {
                if (c.getBusinessName() == null) missing.add("businessName");
                if (c.getIdNumber() == null) missing.add("idNumber (registration number)");
                if (c.getPhone() == null) missing.add("phone");
                if (c.getIdNumber() != null && c.getIdType() == null) c.setIdType(IdType.BUSINESS_REGISTRATION);
            }
            case JOINT -> {
                if (c.getBusinessName() == null) missing.add("businessName (joint account name)");
                Set<UUID> holderIds = r.getJointHolderIds() == null ? Set.of() : r.getJointHolderIds();
                if (holderIds.size() < 2) {
                    throw new AfriException("A joint customer needs at least two holders", ResponseEnum.VALIDATION_ERROR);
                }
                List<Customer> holders = customerRepository.findByIdInAndTenantId(holderIds, tenantId);
                if (holders.size() != holderIds.size()
                        || holders.stream().anyMatch(h -> h.getType() != CustomerType.INDIVIDUAL || !h.isOpen())) {
                    throw new AfriException("Joint holders must be open individual customers of this institution", ResponseEnum.VALIDATION_ERROR);
                }
                c.setJointHolders(new HashSet<>(holders));
            }
        }
        if (!missing.isEmpty()) {
            throw new AfriException("Missing for a " + c.getType() + " customer: " + String.join(", ", missing), ResponseEnum.VALIDATION_ERROR);
        }
    }

    /** FR-CUS-03: an exact ID match blocks; a phone or email match needs a justification. */
    private void checkDuplicatesBeforeSave(Customer c, String justification, UUID selfId) {
        List<DuplicateMatch> matches = findDuplicates(c.getTenantId(), Identity.of(c), c.getEmail(), selfId);
        Optional<DuplicateMatch> blocking = matches.stream().filter(DuplicateMatch::isBlocking).findFirst();
        if (blocking.isPresent()) {
            throw new AfriException("Customer already exists: " + blocking.get().getCustomerNo() + " (" + blocking.get().getDisplayName()
                    + ") has the same ID number", ResponseEnum.VALIDATION_ERROR);
        }
        if (!matches.isEmpty() && blankToNull(justification) == null) {
            throw new AfriException("Possible duplicate of " + String.join(", ", matches.stream().map(m -> m.getCustomerNo()
                    + " (same " + m.getMatchedOn().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ")").distinct().toList())
                    + ". Link to the existing customer or give a duplicateJustification", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private List<DuplicateMatch> findDuplicates(UUID tenantId, Identity identity, String email, UUID selfId) {
        Map<UUID, DuplicateMatch> matches = new LinkedHashMap<>();
        // Joint customers share their holders' details by design, so their ID numbers are not compared
        if (identity.idNumber() != null) {
            customerRepository.findOpenByIdNumber(tenantId, Customer.blindIndex(tenantId, "idNumber", identity.idNumber())).stream()
                    .filter(m -> !m.getId().equals(selfId) && m.getType() != CustomerType.JOINT)
                    .forEach(m -> matches.put(m.getId(), match(m, DuplicateMatch.MatchedOn.ID_NUMBER, true)));
        }
        String normalizedEmail = blankToNull(email == null ? null : email.trim().toLowerCase(Locale.ROOT));
        if (identity.phone() != null || normalizedEmail != null) {
            customerRepository.findOpenByPhoneOrEmail(tenantId, Customer.blindIndex(tenantId, "phone", identity.phone()),
                            Customer.blindIndex(tenantId, "email", normalizedEmail)).stream()
                    .filter(m -> !m.getId().equals(selfId) && !matches.containsKey(m.getId()))
                    .forEach(m -> matches.put(m.getId(), match(m, Objects.equals(m.getPhone(), identity.phone())
                            ? DuplicateMatch.MatchedOn.PHONE : DuplicateMatch.MatchedOn.EMAIL, false)));
        }
        return new ArrayList<>(matches.values());
    }

    private static DuplicateMatch match(Customer m, DuplicateMatch.MatchedOn on, boolean blocking) {
        return new DuplicateMatch(m.getId(), m.getCustomerNo(), m.getDisplayName(), Masking.phone(m.getPhone()), on, blocking);
    }

    // ---- helpers ----

    private CustomerDetail detail(Customer c) {
        return CustomerMapper.detail(c, historyRepository.findByCustomerIdOrderByCreatedAtDesc(c.getId()),
                changeRequestRepository.findByCustomerIdAndStatus(c.getId(), ChangeRequestStatus.PENDING_APPROVAL));
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<UUID> activeIdByPhone(UUID tenantId, String phone) {
        if (phone == null || phone.isBlank()) return java.util.Optional.empty();
        String normalised;
        try {
            normalised = PhoneNumbers.normalize(phone, country(tenantId));
        } catch (RuntimeException e) {
            return java.util.Optional.empty();
        }
        return customerRepository.findOpenByPhoneOrEmail(tenantId, Customer.blindIndex(tenantId, "phone", normalised), null).stream()
                .filter(c -> c.getStatus() == CustomerStatus.ACTIVE).map(Customer::getId).findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean idNumberMatches(UUID tenantId, UUID customerId, String idNumber) {
        String n = normalizeId(idNumber);
        return n != null && customerRepository.findByIdAndTenantId(customerId, tenantId)
                .map(c -> Customer.blindIndex(tenantId, "idNumber", n).equals(c.getIdNumberIndex())).orElse(false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CustomerProductView> openByOfficer(UUID tenantId, UUID officerId) {
        return customerRepository.findOpenByOfficer(tenantId, officerId).stream().map(c -> new CustomerProductView(c.getId(), c.getTenantId(), c.getCustomerNo(),
                c.getDisplayName(), c.getType(), c.getStatus(), c.getSegment(), c.getDateOfBirth(), c.getBranchId(), c.getOfficerId(),
                c.getType() == CustomerType.JOINT ? c.getJointHolders().stream().map(Customer::getId).collect(java.util.stream.Collectors.toSet()) : Set.of())).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countOpenByOfficer(UUID tenantId, UUID officerId) {
        return customerRepository.findOpenByOfficer(tenantId, officerId).size();
    }

    @Override
    @Transactional
    public int reassignPortfolio(UUID tenantId, UUID fromOfficerId, UUID toOfficerId, UUID actorId) {
        List<Customer> customers = customerRepository.findOpenByOfficer(tenantId, fromOfficerId);
        for (Customer c : customers) {
            c.setOfficerId(toOfficerId);
            c.setUpdatedBy(actorId);
        }
        customerRepository.saveAll(customers);
        log.info("{} customers moved from officer {} to {} by {}", customers.size(), fromOfficerId, toOfficerId, actorId);
        return customers.size();
    }

    /** Customers are served by an active branch or service centre of their institution. */
    private void checkBranch(UUID tenantId, UUID branchId) {
        if (branchId != null) {
            orgUnitDirectory.requireOperatingUnit(tenantId, branchId);
        }
    }

    private Customer find(UUID customerId, AuthContext ctx) {
        // Another institution's customer is "not found", not "forbidden", so its existence is not revealed
        return customerRepository.findByIdAndTenantId(customerId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Customer not found", ResponseEnum.NOT_FOUND));
    }

    private CustomerChangeRequest findRequest(UUID requestId, AuthContext ctx) {
        return changeRequestRepository.findByIdAndTenantId(requestId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Change request not found", ResponseEnum.NOT_FOUND));
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Customers belong to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }

    private static void requireOpen(Customer customer) {
        if (!customer.isOpen()) {
            throw new AfriException("A closed customer cannot be changed", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private String country(UUID tenantId) {
        return tenantService.getTenant(tenantId).getCountryCode();
    }

    private void publish(CustomerLifecycleEvent.Type type, Customer c, UUID survivorId, UUID actorId) {
        eventPublisher.publishEvent(new CustomerLifecycleEvent(type, c.getTenantId(), c.getId(), c.getCustomerNo(), c.getStatus(),
                survivorId, actorId));
    }

    private static String displayName(Customer c) {
        if (c.getType() != CustomerType.INDIVIDUAL && c.getBusinessName() != null) {
            return c.getBusinessName();
        }
        String person = String.join(" ", Stream.of(c.getFirstName(), c.getMiddleName(), c.getLastName())
                .filter(Objects::nonNull).toList());
        return person.isBlank() ? (c.getBusinessName() == null ? "Unnamed customer" : c.getBusinessName()) : person;
    }

    static String normalizeId(String id) {
        return blankToNull(id == null ? null : id.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT));
    }

    private static String changed(String current, String requested) {
        return Objects.equals(current, requested) ? null : requested;
    }

    private static String orElse(String value, String fallback) {
        return value != null ? value : fallback;
    }

    private static String trimToNull(String s) {
        return blankToNull(s == null ? null : s.trim());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
