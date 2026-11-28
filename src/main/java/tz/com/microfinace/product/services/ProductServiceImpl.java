package tz.com.microfinace.product.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.product.dto.*;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.product.repositories.ProductChangeRepository;
import tz.com.microfinace.product.repositories.ProductPolicyRepository;
import tz.com.microfinace.product.repositories.ProductRepository;
import tz.com.microfinace.product.repositories.ProductVersionRepository;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class ProductServiceImpl implements ProductService, ProductCatalog {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ProductTaxes productTaxes;

    static final List<AllocationComponent> DEFAULT_ALLOCATION =
            List.of(AllocationComponent.PENALTIES, AllocationComponent.FEES, AllocationComponent.INTEREST, AllocationComponent.PRINCIPAL);
    /** Murabaha receivable (cost, profit), deferred profit, assets bought for sale, charity fund, profit income. */
    static final List<String> ISLAMIC_ACCOUNTS = List.of("1270", "1275", "1276", "1360", "2730", "4160");
    private static final Set<VersionStatus> OPEN = EnumSet.of(VersionStatus.DRAFT, VersionStatus.IN_REVIEW);
    private static final String SETTLEMENT = "SETTLEMENT";

    private final ProductRepository productRepository;
    private final ProductVersionRepository versionRepository;
    private final ProductPolicyRepository policyRepository;
    private final ProductChangeRepository changeRepository;
    private final TenantService tenantService;
    private final OrgUnitDirectory orgUnitDirectory;
    private final ApplicationEventPublisher eventPublisher;
    private final JsonMapper jsonMapper;
    private final GlAccountDirectory glAccountDirectory;

    // ---------------------------------------------------------------- products

    @Override
    @Transactional(readOnly = true)
    public List<ProductResponse> getProducts(ProductFamily family, ProductStatus status, AuthContext ctx) {
        return productRepository.search(requireTenant(ctx), family, status).stream().map(this::response).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ProductResponse getProduct(UUID productId, AuthContext ctx) {
        return response(find(productId, ctx));
    }

    @Override
    @Transactional
    public ProductResponse createProduct(ProductRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        String code = request.getCode().trim().toUpperCase(Locale.ROOT);
        if (productRepository.existsByTenantIdAndCodeIgnoreCase(tenantId, code)) {
            throw new AfriException("Product code " + code + " is already used", ResponseEnum.VALIDATION_ERROR);
        }
        Product product = new Product();
        product.setTenantId(tenantId);
        product.setCode(code);
        product.setName(request.getName().trim());
        product.setDescription(blankToNull(request.getDescription()));
        product.setCategory(request.getCategory());
        product.setFamily(request.getCategory().family());
        product.setStatus(ProductStatus.ACTIVE);
        product.setCreatedBy(ctx.userId());

        ProductVersion version = new ProductVersion();
        version.setTenantId(tenantId);
        version.setVersionNo(1);
        version.setStatus(VersionStatus.DRAFT);
        apply(version, request.getTerms(), tenantId);
        validateContent(product, version);
        ensureIslamicAccounts(tenantId, version, ctx);
        product = productRepository.save(product);
        version.setProductId(product.getId());
        markEdited(version, ctx);
        version.setCreatedBy(ctx.userId());
        version = versionRepository.save(version);
        record(product, version, ProductChangeAction.CREATED, null, json(version), null, ctx);
        log.info("Product {} ({}) created by {}", code, product.getCategory(), ctx.userId());
        return response(product);
    }

    @Override
    @Transactional
    public ProductResponse retire(UUID productId, String reason, AuthContext ctx) {
        Product product = find(productId, ctx);
        if (!product.isActive()) {
            throw new AfriException("The product is already retired", ResponseEnum.VALIDATION_ERROR);
        }
        if (reason == null || reason.isBlank()) {
            throw new AfriException("Give the reason for retiring the product", ResponseEnum.VALIDATION_ERROR);
        }
        product.setStatus(ProductStatus.RETIRED);
        product.setRetiredAt(LocalDateTime.now());
        product.setRetiredBy(ctx.userId());
        product.setRetireReason(reason.trim());
        product.setUpdatedBy(ctx.userId());
        // Unfinished versions can never go live; published ones stay for the accounts opened on them
        for (ProductVersion open : versionRepository.findByProductIdAndStatusIn(productId, OPEN)) {
            open.setStatus(VersionStatus.INACTIVE);
            versionRepository.save(open);
        }
        productRepository.save(product);
        record(product, null, ProductChangeAction.RETIRED, null, null, reason, ctx);
        eventPublisher.publishEvent(new ProductLifecycleEvent(ProductLifecycleEvent.Type.PRODUCT_RETIRED, product.getTenantId(),
                product.getId(), product.getCode(), null, null, ctx.userId()));
        log.info("Product {} retired by {}: {}", product.getCode(), ctx.userId(), reason);
        return response(product);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProductChangeResponse> getHistory(UUID productId, AuthContext ctx) {
        Product product = find(productId, ctx);
        return changeRepository.findByProductIdOrderByCreatedAtDesc(product.getId()).stream().map(ProductChangeResponse::from).toList();
    }

    // ---------------------------------------------------------------- versions

    @Override
    @Transactional(readOnly = true)
    public VersionResponse getVersion(UUID productId, int versionNo, AuthContext ctx) {
        Product product = find(productId, ctx);
        return toResponse(findVersion(product, versionNo), product);
    }

    @Override
    @Transactional
    public VersionResponse createVersion(UUID productId, AuthContext ctx) {
        Product product = findActive(productId, ctx);
        if (!versionRepository.findByProductIdAndStatusIn(productId, OPEN).isEmpty()) {
            throw new AfriException("A draft or a version in review already exists; finish it first", ResponseEnum.VALIDATION_ERROR);
        }
        ProductVersion latest = versionRepository.findByProductIdOrderByVersionNoDesc(productId).get(0);
        ProductVersion copy = new ProductVersion();
        copy.setTenantId(product.getTenantId());
        copy.setProductId(productId);
        copy.setVersionNo(latest.getVersionNo() + 1);
        copy.setStatus(VersionStatus.DRAFT);
        apply(copy, toRequest(latest), product.getTenantId());
        markEdited(copy, ctx);
        copy.setCreatedBy(ctx.userId());
        copy = versionRepository.save(copy);
        record(product, copy, ProductChangeAction.VERSION_CREATED, null, json(copy), "Copied from version " + latest.getVersionNo(), ctx);
        return toResponse(copy, product);
    }

    @Override
    @Transactional
    public VersionResponse updateVersion(UUID productId, int versionNo, VersionRequest request, AuthContext ctx) {
        Product product = findActive(productId, ctx);
        ProductVersion version = findVersion(product, versionNo);
        if (version.getStatus() != VersionStatus.DRAFT) {
            throw new AfriException("Only a draft can be changed; create a new version", ResponseEnum.VALIDATION_ERROR);
        }
        String before = json(version);
        apply(version, request, product.getTenantId());
        validateContent(product, version);
        ensureIslamicAccounts(product.getTenantId(), version, ctx);
        markEdited(version, ctx);
        version.setUpdatedBy(ctx.userId());
        versionRepository.save(version);
        record(product, version, ProductChangeAction.EDITED, before, json(version), null, ctx);
        return toResponse(version, product);
    }

    @Override
    @Transactional
    public SimulationResult simulate(UUID productId, int versionNo, SimulationRequest request, AuthContext ctx) {
        Product product = find(productId, ctx);
        ProductVersion version = findVersion(product, versionNo);
        SimulationRequest in = request == null ? new SimulationRequest() : request;
        SimulationResult result = product.getFamily() == ProductFamily.LOAN ? simulateLoan(version, in) : simulateSavings(version, in);
        result.setWarnings(blockers(product, version, false));
        if (version.getStatus() == VersionStatus.DRAFT) {
            version.setSimulatedAt(LocalDateTime.now());
            versionRepository.save(version);
        }
        return result;
    }

    @Override
    @Transactional
    public VersionResponse submit(UUID productId, int versionNo, AuthContext ctx) {
        Product product = findActive(productId, ctx);
        ProductVersion version = findVersion(product, versionNo);
        if (version.getStatus() != VersionStatus.DRAFT) {
            throw new AfriException("Version " + versionNo + " is " + version.getStatus() + ", not a draft", ResponseEnum.VALIDATION_ERROR);
        }
        List<String> blockers = blockers(product, version, true);
        if (!blockers.isEmpty()) {
            throw new AfriException("Version " + versionNo + " cannot be submitted: " + String.join("; ", blockers), ResponseEnum.VALIDATION_ERROR);
        }
        version.setStatus(VersionStatus.IN_REVIEW);
        version.setSubmittedBy(ctx.userId());
        version.setSubmittedAt(LocalDateTime.now());
        version.setReviewComment(null);
        versionRepository.save(version);
        record(product, version, ProductChangeAction.SUBMITTED, null, null, null, ctx);
        return toResponse(version, product);
    }

    @Override
    @Transactional
    public VersionResponse publish(UUID productId, int versionNo, PublishRequest request, AuthContext ctx) {
        Product product = findActive(productId, ctx);
        ProductVersion version = findInReview(product, versionNo);
        // Neither the author of the content nor the submitter can publish it (FR-PRD-05)
        AccessChangeRequest.requireDifferent(version.getSubmittedBy(), ctx.userId());
        AccessChangeRequest.requireDifferent(version.getEditedBy(), ctx.userId());
        List<String> blockers = blockers(product, version, false); // caps or mapping may have changed since submission
        if (!blockers.isEmpty()) {
            throw new AfriException("Version " + versionNo + " cannot be published: " + String.join("; ", blockers), ResponseEnum.VALIDATION_ERROR);
        }
        LocalDate today = LocalDate.now();
        LocalDate from = request == null || request.getEffectiveFrom() == null ? today : request.getEffectiveFrom();
        if (from.isBefore(today)) {
            throw new AfriException("The effective date cannot be in the past", ResponseEnum.VALIDATION_ERROR);
        }
        for (ProductVersion live : versionRepository.findByProductIdAndStatusIn(productId, EnumSet.of(VersionStatus.PUBLISHED))) {
            if (live.getEffectiveTo() != null && live.getEffectiveTo().isBefore(from)) {
                continue;
            }
            if (!live.getEffectiveFrom().isBefore(from)) {
                throw new AfriException("Version " + live.getVersionNo() + " takes effect on " + live.getEffectiveFrom()
                        + "; choose a later date", ResponseEnum.VALIDATION_ERROR);
            }
            live.setEffectiveTo(from.minusDays(1)); // existing accounts keep it; new sales move to the new version
            versionRepository.save(live);
        }
        version.setStatus(VersionStatus.PUBLISHED);
        version.setEffectiveFrom(from);
        version.setEffectiveTo(null);
        version.setApprovedBy(ctx.userId());
        version.setApprovedAt(LocalDateTime.now());
        version.setReviewComment(request == null ? null : blankToNull(request.getComment()));
        versionRepository.save(version);
        record(product, version, ProductChangeAction.PUBLISHED, null, null, "Effective from " + from, ctx);
        eventPublisher.publishEvent(new ProductLifecycleEvent(ProductLifecycleEvent.Type.PRODUCT_PUBLISHED, product.getTenantId(),
                product.getId(), product.getCode(), versionNo, from, ctx.userId()));
        log.info("Product {} version {} published by {}, effective {}", product.getCode(), versionNo, ctx.userId(), from);
        return toResponse(version, product);
    }

    @Override
    @Transactional
    public VersionResponse reject(UUID productId, int versionNo, String comment, AuthContext ctx) {
        Product product = findActive(productId, ctx);
        ProductVersion version = findInReview(product, versionNo);
        AccessChangeRequest.requireDifferent(version.getSubmittedBy(), ctx.userId());
        if (comment == null || comment.isBlank()) {
            throw new AfriException("Tell the product manager what to change", ResponseEnum.VALIDATION_ERROR);
        }
        version.setStatus(VersionStatus.DRAFT);
        version.setReviewComment(comment.trim());
        version.setSubmittedBy(null);
        version.setSubmittedAt(null);
        versionRepository.save(version);
        record(product, version, ProductChangeAction.REJECTED, null, null, comment, ctx);
        return toResponse(version, product);
    }

    // ---------------------------------------------------------------- policy

    @Override
    @Transactional(readOnly = true)
    public ProductPolicyDto getPolicy(AuthContext ctx) {
        return policyRepository.findByTenantId(requireTenant(ctx))
                .map(p -> new ProductPolicyDto(p.getMaxLoanRate(), p.getMaxApr()))
                .orElseGet(ProductPolicyDto::new);
    }

    @Override
    @Transactional
    public ProductPolicyDto updatePolicy(ProductPolicyDto request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        ProductPolicy policy = policyRepository.findByTenantId(tenantId).orElseGet(() -> {
            ProductPolicy p = new ProductPolicy();
            p.setTenantId(tenantId);
            p.setCreatedBy(ctx.userId());
            return p;
        });
        log.info("Pricing caps of tenant {} changed by {}: max rate {} -> {}, max APR {} -> {}", tenantId, ctx.userId(),
                policy.getMaxLoanRate(), request.getMaxLoanRate(), policy.getMaxApr(), request.getMaxApr());
        policy.setMaxLoanRate(request.getMaxLoanRate());
        policy.setMaxApr(request.getMaxApr());
        policy.setUpdatedBy(ctx.userId());
        policyRepository.save(policy);
        return new ProductPolicyDto(policy.getMaxLoanRate(), policy.getMaxApr());
    }

    // ---------------------------------------------------------------- catalog for other packages

    @Override
    @Transactional(readOnly = true)
    public VersionResponse requireSellable(UUID tenantId, UUID productId, UUID orgUnitId, LocalDate on) {
        Product product = productRepository.findByIdAndTenantId(productId, tenantId)
                .orElseThrow(() -> new AfriException("Product not found", ResponseEnum.NOT_FOUND));
        if (!product.isActive()) {
            throw new AfriException(product.getName() + " is retired", ResponseEnum.VALIDATION_ERROR);
        }
        ProductVersion version = versionRepository.findByProductIdAndStatusIn(productId, EnumSet.of(VersionStatus.PUBLISHED)).stream()
                .filter(v -> v.isEffectiveOn(on)).findFirst()
                .orElseThrow(() -> new AfriException(product.getName() + " is not on sale on " + on, ResponseEnum.VALIDATION_ERROR));
        if (orgUnitId != null && !version.getAvailableOrgUnitIds().isEmpty() && !version.getAvailableOrgUnitIds().contains(orgUnitId)) {
            throw new AfriException(product.getName() + " is not sold at this branch", ResponseEnum.VALIDATION_ERROR);
        }
        return withTaxes(toResponse(version, product), tenantId, on);
    }

    @Override
    @Transactional(readOnly = true)
    public VersionResponse getVersion(UUID tenantId, UUID productVersionId) {
        ProductVersion version = versionRepository.findByIdAndTenantId(productVersionId, tenantId)
                .orElseThrow(() -> new AfriException("Product version not found", ResponseEnum.NOT_FOUND));
        return withTaxes(toResponse(version, productRepository.findById(version.getProductId()).orElseThrow()), tenantId, LocalDate.now());
    }

    /**
     * The tax rules in force replace the product's own fee tax and withholding rates (BP-57); copies, so the stored
     * version is never changed.
     */
    private VersionResponse withTaxes(VersionResponse r, UUID tenantId, LocalDate on) {
        if (productTaxes == null) return r;
        ProductTaxes.Rates rates = productTaxes.ratesFor(tenantId, r.getProductId(), on == null ? LocalDate.now() : on);
        if (rates == null) return r;
        if (r.getFees() != null && !rates.feeRates().isEmpty()) {
            List<ProductFee> fees = new ArrayList<>();
            for (ProductFee f : r.getFees()) {
                ProductFee c = new ProductFee();
                org.springframework.beans.BeanUtils.copyProperties(f, c);
                if (rates.feeRates().containsKey(f.getType())) c.setTaxRate(rates.feeRates().get(f.getType()));
                fees.add(c);
            }
            r.setFees(fees);
        }
        if (r.getSavingsTerms() != null && rates.withholdingRate() != null) {
            SavingsTerms t = new SavingsTerms();
            org.springframework.beans.BeanUtils.copyProperties(r.getSavingsTerms(), t);
            t.setWithholdingTaxRate(rates.withholdingRate());
            r.setSavingsTerms(t);
        }
        return r;
    }

    // ---------------------------------------------------------------- rules

    /** Copies a request into a draft, filling defaults. */
    private void apply(ProductVersion v, VersionRequest r, UUID tenantId) {
        v.setCurrency(r.getCurrency() != null ? r.getCurrency() : baseCurrency(tenantId));
        LoanTerms loan = r.getLoanTerms();
        if (loan != null) {
            loan.setDaysInYear(loan.getDaysInYear() == null ? 365 : loan.getDaysInYear());
            loan.setGracePeriods(loan.getGracePeriods() == null ? 0 : loan.getGracePeriods());
            loan.setMoratoriumDays(loan.getMoratoriumDays() == null ? 0 : loan.getMoratoriumDays());
            loan.setGuarantorsRequired(loan.getGuarantorsRequired() == null ? 0 : loan.getGuarantorsRequired());
            loan.setCollateralRequired(Boolean.TRUE.equals(loan.getCollateralRequired()));
        }
        SavingsTerms savings = r.getSavingsTerms();
        if (savings != null) {
            if (savings.getInterestBalanceBasis() == null) savings.setInterestBalanceBasis(InterestBalanceBasis.DAILY_BALANCE);
            if (savings.getInterestPostingFrequency() == null) savings.setInterestPostingFrequency(InterestPostingFrequency.MONTHLY);
            if (savings.getWithdrawalsAllowed() == null) savings.setWithdrawalsAllowed(true);
        }
        v.setLoanTerms(loan);
        v.setSavingsTerms(savings);
        replace(v.getRepaymentFrequencies(), r.getRepaymentFrequencies());
        List<AllocationComponent> order = r.getAllocationOrder() == null || r.getAllocationOrder().isEmpty() ? DEFAULT_ALLOCATION : r.getAllocationOrder();
        v.getAllocationOrder().clear();
        if (loan != null) {
            v.getAllocationOrder().addAll(order);
        }
        v.setPrepaymentBehaviour(loan == null ? null
                : r.getPrepaymentBehaviour() != null ? r.getPrepaymentBehaviour() : PrepaymentBehaviour.REDUCE_TENURE);
        v.getFees().clear();
        for (ProductFee f : orEmpty(r.getFees())) {
            String channels = f.getChannels() == null || f.getChannels().isBlank() ? null
                    : String.join(" ", new TreeSet<>(Arrays.asList(f.getChannels().trim().toUpperCase(Locale.ROOT).split("[\\s,]+"))));
            v.getFees().add(new ProductFee(f.getCode().trim().toUpperCase(Locale.ROOT), f.getType(), f.getBasis(), f.getValue(),
                    f.getChargeTime(), f.getTaxRate(), Boolean.TRUE.equals(f.getEirIncluded()), channels));
        }
        v.getPenalties().clear();
        for (ProductPenalty p : orEmpty(r.getPenalties())) {
            v.getPenalties().add(new ProductPenalty(p.getTriggerDpd(), p.getBasis(), p.getValue(), p.getFrequency(), p.getCap(),
                    p.getGraceDays() == null ? 0 : p.getGraceDays()));
        }
        replace(v.getEligibleCustomerTypes(), r.getEligibleCustomerTypes());
        replace(v.getEligibleSegments(), r.getEligibleSegments());
        v.setMinAge(r.getMinAge());
        v.setMaxAge(r.getMaxAge());
        v.setMinKycTier(r.getMinKycTier());
        v.setMinLoanCycle(r.getMinLoanCycle());
        v.setMaxLoanCycle(r.getMaxLoanCycle());
        v.setMinSavingsRatioPercent(r.getMinSavingsRatioPercent());
        v.setMinScore(r.getMinScore());
        replace(v.getAvailableOrgUnitIds(), r.getAvailableOrgUnitIds());
        replace(v.getRequiredDocuments(), r.getRequiredDocuments());
        v.setSharia(copy(r.getSharia()));
        if (v.getSharia() != null && v.getSharia().getApprovalRef() != null) v.getSharia().setApprovalRef(blankToNull(v.getSharia().getApprovalRef().trim()));
        v.getGlMappings().clear();
        if (r.getGlMappings() != null) {
            r.getGlMappings().forEach((role, code) -> {
                if (role != null && code != null && !code.isBlank()) v.getGlMappings().put(role, code.trim());
            });
        }
    }

    /** Islamic accounts of the default chart (BP-67) for charts loaded before they existed; only default-chart codes are added. */
    private void ensureIslamicAccounts(UUID tenantId, ProductVersion v, AuthContext ctx) {
        if (v.getSharia() == null) return;
        for (String code : ISLAMIC_ACCOUNTS) glAccountDirectory.ensureDefaultAccount(tenantId, code, ctx.userId());
    }

    /** Checks that the terms make sense together; completeness for publishing is checked by {@link #blockers}. */
    void validateContent(Product product, ProductVersion v) {
        List<String> errors = new ArrayList<>();
        if (product.getFamily() == ProductFamily.LOAN) {
            validateLoan(v, errors);
            if (v.getSharia() != null) validateIslamic(v, errors);
        } else {
            if (v.getSharia() != null) errors.add("Islamic contract terms apply to financing products, not savings");
            validateSavings(product.getCategory(), v, errors);
        }
        Set<String> codes = new HashSet<>();
        Set<FeeChargeTime> allowedTimes = product.getFamily() == ProductFamily.LOAN ? FeeChargeTime.LOAN : FeeChargeTime.SAVINGS;
        for (ProductFee f : v.getFees()) {
            if (!codes.add(f.getCode())) errors.add("Fee code " + f.getCode() + " is used twice");
            if (!allowedTimes.contains(f.getChargeTime())) errors.add("Fee " + f.getCode() + ": " + f.getChargeTime() + " does not apply to " + product.getFamily() + " products");
            if (f.getBasis() == FeeBasis.PERCENT && f.getValue().compareTo(BigDecimal.valueOf(100)) > 0) errors.add("Fee " + f.getCode() + " is above 100%");
            if (f.getChannels() != null && f.getType() != FeeType.WITHDRAWAL) errors.add("Fee " + f.getCode() + ": channels apply to withdrawal fees only");
            if (f.getChannels() != null && !ProductFee.WITHDRAWAL_CHANNELS.containsAll(Arrays.asList(f.getChannels().split(" ")))) {
                errors.add("Fee " + f.getCode() + ": the channels are " + new TreeSet<>(ProductFee.WITHDRAWAL_CHANNELS));
            }
            if (f.getType() == FeeType.INSURANCE && ((f.getChargeTime() != FeeChargeTime.UPFRONT && f.getChargeTime() != FeeChargeTime.DEDUCTED_AT_DISBURSEMENT)
                    || Boolean.TRUE.equals(f.getEirIncluded()) || (f.getTaxRate() != null && f.getTaxRate().signum() > 0))) {
                errors.add("Fee " + f.getCode() + ": an insurance premium is collected at disbursement, untaxed and outside the effective rate (it is the insurer's)");
            }
        }
        for (ProductPenalty p : v.getPenalties()) {
            if (p.getBasis() != PenaltyBasis.FLAT && p.getValue().compareTo(BigDecimal.valueOf(100)) > 0) errors.add("A penalty percentage is above 100%");
        }
        if (v.getMinAge() != null && v.getMaxAge() != null && v.getMinAge() > v.getMaxAge()) errors.add("Minimum age is above maximum age");
        if (v.getMinLoanCycle() != null && v.getMaxLoanCycle() != null && v.getMinLoanCycle() > v.getMaxLoanCycle()) errors.add("Minimum loan cycle is above maximum loan cycle");
        if (!errors.isEmpty()) {
            throw new AfriException(String.join("; ", errors), ResponseEnum.VALIDATION_ERROR);
        }
        for (UUID unit : v.getAvailableOrgUnitIds()) {
            orgUnitDirectory.requireOperatingUnit(product.getTenantId(), unit);
        }
    }

    private static void validateLoan(ProductVersion v, List<String> errors) {
        LoanTerms t = v.getLoanTerms();
        if (t == null) {
            errors.add("Loan terms are required");
            return;
        }
        if (v.getSavingsTerms() != null) errors.add("Savings terms do not apply to a loan product");
        if (t.getMinAmount().compareTo(t.getMaxAmount()) > 0) errors.add("Minimum amount is above maximum amount");
        if (t.getMinTenure() > t.getMaxTenure()) errors.add("Minimum tenure is above maximum tenure");
        if (t.getMinRate().compareTo(t.getDefaultRate()) > 0 || t.getDefaultRate().compareTo(t.getMaxRate()) > 0) {
            errors.add("The default rate must lie between the minimum and maximum rate");
        }
        if (t.getDaysInYear() != 360 && t.getDaysInYear() != 365) errors.add("Days in year must be 360 or 365");
        if (t.getGracePeriods() >= t.getMinTenure()) errors.add("Grace periods must be fewer than the minimum tenure");
        if ((t.getStepUpPercent() == null) != (t.getStepUpEveryPeriods() == null)) errors.add("A step-up needs both its percentage and how many periods each step lasts");
        if (t.getStepUpPercent() != null && t.getInterestMethod() != InterestMethod.DECLINING_EQUAL_INSTALMENT) errors.add("A step-up schedule applies to equal instalments only");
        if (Boolean.TRUE.equals(t.getTranchesAllowed()) && v.getSharia() != null) errors.add("An Islamic contract is not paid out in tranches");
        if (v.getRepaymentFrequencies().isEmpty()) errors.add("Choose at least one repayment frequency");
        if (v.getAllocationOrder().size() != AllocationComponent.values().length || !EnumSet.copyOf(v.getAllocationOrder()).equals(EnumSet.allOf(AllocationComponent.class))) {
            errors.add("The allocation order must list penalties, fees, interest and principal once each");
        }
    }

    /**
     * Islamic financing (BP-67, FR-PRD-09): the profit is fixed when the contract is signed, so it cannot depend on time
     * (no daily accrual, no moratorium profit); a Qard Hasan carries no profit at all and only flat service fees.
     */
    static void validateIslamic(ProductVersion v, List<String> errors) {
        LoanTerms t = v.getLoanTerms();
        IslamicContractType type = v.getSharia().getContractType();
        if (t == null || type == null) return;
        boolean declining = type == IslamicContractType.MUSHARAKAH && t.getInterestMethod() == InterestMethod.DECLINING_EQUAL_INSTALMENT; // rent on the institution's shrinking share
        if (t.getInterestMethod() != InterestMethod.FLAT && t.getInterestMethod() != InterestMethod.BALLOON && !declining) {
            errors.add(type + ": the profit is fixed at signing, so use FLAT (equal profit per instalment) or BALLOON, not " + t.getInterestMethod());
        }
        if (t.getMoratoriumDays() != null && t.getMoratoriumDays() > 0) errors.add(type + ": a moratorium cannot add profit for the time it lasts; set moratorium days to 0");
        if (type == IslamicContractType.QARD_HASAN) {
            if (t.getMaxRate().signum() != 0 || t.getDefaultRate().signum() != 0) errors.add("A Qard Hasan carries no profit: all rates must be 0");
            if (v.getFees().stream().anyMatch(f -> f.getBasis() == FeeBasis.PERCENT)) errors.add("A Qard Hasan may only charge flat fees for the actual cost of the service, not a percentage");
        }
    }

    private static void validateSavings(ProductCategory category, ProductVersion v, List<String> errors) {
        SavingsTerms t = v.getSavingsTerms();
        if (t == null) {
            errors.add("Savings terms are required");
            return;
        }
        if (v.getLoanTerms() != null) errors.add("Loan terms do not apply to a savings product");
        if (!v.getRepaymentFrequencies().isEmpty()) errors.add("Repayment frequencies do not apply to a savings product");
        if (!v.getPenalties().isEmpty()) errors.add("Late-payment penalties do not apply to a savings product");
        boolean termed = category == ProductCategory.FIXED_DEPOSIT || category == ProductCategory.LOCKED_SAVINGS;
        if (termed && (t.getMinTermMonths() == null || t.getMaxTermMonths() == null)) errors.add("Give the minimum and maximum term");
        if (t.getMinTermMonths() != null && t.getMaxTermMonths() != null && t.getMinTermMonths() > t.getMaxTermMonths()) errors.add("Minimum term is above maximum term");
        if (category == ProductCategory.LOCKED_SAVINGS && t.getWithdrawalsAllowed()) errors.add("Locked savings cannot allow withdrawals before maturity");
        if (t.getMinOpeningBalance() != null && t.getMinBalance() != null && t.getMinOpeningBalance().compareTo(t.getMinBalance()) < 0) {
            errors.add("The opening balance must be at least the minimum balance");
        }
        if (t.getInterestPostingFrequency() == InterestPostingFrequency.AT_MATURITY && !termed) errors.add("Interest at maturity needs a term product");
    }

    /** What stops a version from going live: GL mapping, pricing caps and, for submission, a simulation of the latest content. */
    List<String> blockers(Product product, ProductVersion v, boolean requireSimulation) {
        List<String> blockers = new ArrayList<>();
        IslamicContractType islamic = v.getSharia() == null ? null : v.getSharia().getContractType();
        Set<GlRole> required = EnumSet.copyOf(islamic != null ? GlRole.requiredFor(islamic) : GlRole.requiredFor(product.getFamily()));
        if (v.getFees().stream().anyMatch(f -> f.getTaxRate() != null && f.getTaxRate().signum() > 0)) {
            required.add(GlRole.TAX_PAYABLE);
        }
        required.removeAll(v.getGlMappings().keySet());
        if (islamic != null) { // BP-67: the Sharia board approves each version before it goes live
            if (!islamic.supported()) blockers.add("A Mudarabah is not a loan product: run it in the Mudarabah module (profit and loss sharing)");
            if (v.getSharia().getApprovalRef() == null) blockers.add("Sharia board approval reference is missing");
            if (v.getGlMappings().containsKey(GlRole.PENALTY_INCOME)) blockers.add("An Islamic product cannot map late charges to penalty income: they go to the charity fund");
        }
        if (!required.isEmpty()) {
            blockers.add("GL accounts not mapped: " + required);
        }
        // Mapped accounts must exist in the chart, take postings and be of the right class
        v.getGlMappings().forEach((role, code) -> glAccountDirectory.postingProblem(product.getTenantId(), code, role.accountType())
                .ifPresent(problem -> blockers.add(role + ": " + problem)));
        if (product.getFamily() == ProductFamily.LOAN && v.getLoanTerms() != null) {
            ProductPolicy policy = policyRepository.findByTenantId(product.getTenantId()).orElse(null);
            if (policy != null && policy.getMaxLoanRate() != null && v.getLoanTerms().getMaxRate().compareTo(policy.getMaxLoanRate()) > 0) {
                blockers.add("Maximum rate " + v.getLoanTerms().getMaxRate().stripTrailingZeros().toPlainString() + "% is above the cap of "
                        + policy.getMaxLoanRate().stripTrailingZeros().toPlainString() + "%");
            }
            if (policy != null && policy.getMaxApr() != null && !v.getRepaymentFrequencies().isEmpty()) {
                BigDecimal worst = worstApr(v);
                if (worst.compareTo(policy.getMaxApr()) > 0) {
                    blockers.add("APR reaches " + worst.toPlainString() + "% (highest rate, smallest amount, shortest tenure), above the cap of "
                            + policy.getMaxApr().stripTrailingZeros().toPlainString() + "%");
                }
            }
        }
        if (requireSimulation && (v.getSimulatedAt() == null || (v.getEditedAt() != null && v.getSimulatedAt().isBefore(v.getEditedAt())))) {
            blockers.add("Run a simulation of the latest changes first");
        }
        return blockers;
    }

    /** Highest APR a customer could face: maximum rate at the edges of the amount and tenure ranges, every frequency. */
    private BigDecimal worstApr(ProductVersion v) {
        LoanTerms t = v.getLoanTerms();
        BigDecimal worst = BigDecimal.ZERO;
        for (RepaymentFrequency f : v.getRepaymentFrequencies()) {
            for (BigDecimal amount : List.of(t.getMinAmount(), t.getMaxAmount())) {
                for (int tenure : new int[]{t.getMinTenure(), t.getMaxTenure()}) {
                    try {
                        worst = worst.max(ScheduleCalculator.calculate(input(v, amount, tenure, f, t.getMaxRate(), LocalDate.now())).apr());
                    } catch (AfriException e) {
                        // fees larger than the loan: reported by the simulation itself
                    }
                }
            }
        }
        return worst;
    }

    // ---------------------------------------------------------------- simulation

    private SimulationResult simulateLoan(ProductVersion v, SimulationRequest in) {
        LoanTerms t = v.getLoanTerms();
        BigDecimal amount = in.getAmount() != null ? in.getAmount() : t.getMinAmount();
        int tenure = in.getTenure() != null ? in.getTenure() : t.getMinTenure();
        RepaymentFrequency frequency = in.getFrequency() != null ? in.getFrequency()
                : v.getRepaymentFrequencies().contains(RepaymentFrequency.MONTHLY) ? RepaymentFrequency.MONTHLY
                : v.getRepaymentFrequencies().stream().sorted().findFirst().orElse(RepaymentFrequency.MONTHLY);
        BigDecimal rate = in.getRate() != null ? in.getRate() : t.getDefaultRate();
        List<String> outside = new ArrayList<>();
        if (amount.compareTo(t.getMinAmount()) < 0 || amount.compareTo(t.getMaxAmount()) > 0) outside.add("amount");
        if (tenure < t.getMinTenure() || tenure > t.getMaxTenure()) outside.add("tenure");
        if (!v.getRepaymentFrequencies().contains(frequency)) outside.add("frequency");
        if (rate.compareTo(t.getMinRate()) < 0 || rate.compareTo(t.getMaxRate()) > 0) outside.add("rate");
        if (!outside.isEmpty()) {
            throw new AfriException("Outside the product's terms: " + String.join(", ", outside), ResponseEnum.VALIDATION_ERROR);
        }
        LocalDate start = in.getStartDate() != null ? in.getStartDate() : LocalDate.now();
        ScheduleCalculator.Schedule s = ScheduleCalculator.calculate(input(v, amount, tenure, frequency, rate, start), options(v.getLoanTerms(), null));

        SimulationResult r = new SimulationResult();
        r.setCurrency(v.getCurrency());
        r.setAmount(amount);
        r.setTenure(tenure);
        r.setFrequency(frequency.name());
        r.setRate(rate);
        r.setNetDisbursed(s.netDisbursed());
        r.setUpfrontFees(s.upfrontFees());
        r.setDeductedFees(s.deductedFees());
        r.setTotalPrincipal(amount);
        r.setTotalInterest(s.totalInterest());
        r.setTotalFees(s.totalFees());
        r.setTotalPayable(s.totalPayable().add(s.upfrontFees()).add(s.deductedFees()));
        r.setApr(s.apr());
        r.setEffectiveRate(s.effectiveRate());
        r.setSchedule(s.lines().stream().map(l -> new SimulationResult.Instalment(l.number(), l.dueDate(), l.principal(), l.interest(),
                l.fees(), l.total(), l.balanceAfter())).toList());
        r.setSamplePostings(loanPostings(v, amount, s));
        return r;
    }

    private SimulationResult simulateSavings(ProductVersion v, SimulationRequest in) {
        SavingsTerms t = v.getSavingsTerms();
        BigDecimal amount = in.getAmount() != null ? in.getAmount()
                : t.getMinOpeningBalance() != null && t.getMinOpeningBalance().signum() > 0 ? t.getMinOpeningBalance() : BigDecimal.valueOf(100000);
        int months = in.getTenure() != null ? in.getTenure() : t.getMinTermMonths() != null ? t.getMinTermMonths() : 12;
        if (t.getMinOpeningBalance() != null && amount.compareTo(t.getMinOpeningBalance()) < 0) {
            throw new AfriException("The opening deposit is below the product minimum of " + t.getMinOpeningBalance(), ResponseEnum.VALIDATION_ERROR);
        }
        if ((t.getMinTermMonths() != null && months < t.getMinTermMonths()) || (t.getMaxTermMonths() != null && months > t.getMaxTermMonths())) {
            throw new AfriException("The term is outside the product's " + t.getMinTermMonths() + " to " + t.getMaxTermMonths() + " months",
                    ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal rate = in.getRate() != null ? in.getRate() : t.getInterestRate();
        SavingsProjector.Projection p = SavingsProjector.project(amount, in.getMonthlyContribution(), months, rate,
                t.getInterestPostingFrequency(), t.getWithholdingTaxRate(), scale(v.getCurrency()));

        SimulationResult r = new SimulationResult();
        r.setCurrency(v.getCurrency());
        r.setAmount(amount);
        r.setTenure(months);
        r.setRate(rate);
        r.setTotalPrincipal(p.totalDeposited());
        r.setTotalInterest(p.totalInterest());
        r.setTotalTax(p.totalTax());
        r.setTotalPayable(p.finalBalance());
        r.setEffectiveYield(p.effectiveYield());
        r.setProjection(p.months().stream().map(m -> new SimulationResult.SavingsMonth(m.month(), m.deposit(), m.interestAccrued(),
                m.interestPosted(), m.tax(), m.balance())).toList());
        List<SimulationResult.Posting> postings = new ArrayList<>();
        post(postings, v, "DEPOSIT", SETTLEMENT, amount, null);
        post(postings, v, "DEPOSIT", GlRole.SAVINGS_CONTROL.name(), null, amount);
        SavingsProjector.Month first = p.months().get(0);
        post(postings, v, "INTEREST_ACCRUAL", GlRole.INTEREST_EXPENSE.name(), first.interestAccrued(), null);
        post(postings, v, "INTEREST_ACCRUAL", GlRole.INTEREST_PAYABLE.name(), null, first.interestAccrued());
        p.months().stream().filter(m -> m.interestPosted().signum() > 0).findFirst().ifPresent(m -> {
            post(postings, v, "INTEREST_POSTING", GlRole.INTEREST_PAYABLE.name(), m.interestPosted(), null);
            post(postings, v, "INTEREST_POSTING", GlRole.SAVINGS_CONTROL.name(), null, m.interestPosted().subtract(m.tax()));
            post(postings, v, "INTEREST_POSTING", GlRole.WITHHOLDING_TAX_PAYABLE.name(), null, m.tax());
        });
        r.setSamplePostings(postings);
        return r;
    }

    /** Balanced sample journals for the main loan events (BP-05 step 9). */
    private List<SimulationResult.Posting> loanPostings(ProductVersion v, BigDecimal amount, ScheduleCalculator.Schedule s) {
        List<SimulationResult.Posting> out = new ArrayList<>();
        BigDecimal upfrontBase = BigDecimal.ZERO, upfrontTax = BigDecimal.ZERO, deductedBase = BigDecimal.ZERO, deductedTax = BigDecimal.ZERO;
        for (ScheduleCalculator.FeeCharge c : s.feeCharges()) {
            if (c.chargeTime() == FeeChargeTime.UPFRONT) {
                upfrontBase = upfrontBase.add(c.base());
                upfrontTax = upfrontTax.add(c.tax());
            } else if (c.chargeTime() == FeeChargeTime.DEDUCTED_AT_DISBURSEMENT) {
                deductedBase = deductedBase.add(c.base());
                deductedTax = deductedTax.add(c.tax());
            }
        }
        post(out, v, "UPFRONT_FEES", SETTLEMENT, upfrontBase.add(upfrontTax), null);
        post(out, v, "UPFRONT_FEES", GlRole.FEE_INCOME.name(), null, upfrontBase);
        post(out, v, "UPFRONT_FEES", GlRole.TAX_PAYABLE.name(), null, upfrontTax);
        ScheduleCalculator.Line first = s.lines().get(0);
        if (v.getSharia() != null && v.getSharia().getContractType() == IslamicContractType.MURABAHA) {
            // BP-67: the asset bought for the customer is sold at cost plus the fixed profit; the profit is earned per instalment
            post(out, v, "MURABAHA_SALE", GlRole.LOAN_PORTFOLIO.name(), amount, null);
            out.add(new SimulationResult.Posting("MURABAHA_SALE", "MURABAHA_ASSETS", "(assets bought for Murabaha sale, 1360)", null, amount));
            post(out, v, "MURABAHA_SALE", GlRole.INTEREST_RECEIVABLE.name(), s.totalInterest(), null);
            post(out, v, "MURABAHA_SALE", GlRole.DEFERRED_PROFIT.name(), null, s.totalInterest());
            post(out, v, "PROFIT_EARNED", GlRole.DEFERRED_PROFIT.name(), first.interest(), null);
            post(out, v, "PROFIT_EARNED", GlRole.INTEREST_INCOME.name(), null, first.interest());
        } else {
            post(out, v, "DISBURSEMENT", GlRole.LOAN_PORTFOLIO.name(), amount, null);
            post(out, v, "DISBURSEMENT", SETTLEMENT, null, amount.subtract(deductedBase).subtract(deductedTax));
            post(out, v, "DISBURSEMENT", GlRole.FEE_INCOME.name(), null, deductedBase);
            post(out, v, "DISBURSEMENT", GlRole.TAX_PAYABLE.name(), null, deductedTax);
            post(out, v, "INTEREST_ACCRUAL", GlRole.INTEREST_RECEIVABLE.name(), first.interest(), null);
            post(out, v, "INTEREST_ACCRUAL", GlRole.INTEREST_INCOME.name(), null, first.interest());
        }
        post(out, v, "FIRST_REPAYMENT", SETTLEMENT, first.total(), null);
        post(out, v, "FIRST_REPAYMENT", GlRole.FEE_INCOME.name(), null, first.fees());
        post(out, v, "FIRST_REPAYMENT", GlRole.INTEREST_RECEIVABLE.name(), null, first.interest());
        post(out, v, "FIRST_REPAYMENT", GlRole.LOAN_PORTFOLIO.name(), null, first.principal());
        return out;
    }

    private static void post(List<SimulationResult.Posting> out, ProductVersion v, String event, String role, BigDecimal debit, BigDecimal credit) {
        BigDecimal amount = debit != null ? debit : credit;
        if (amount == null || amount.signum() == 0) {
            return;
        }
        String account = SETTLEMENT.equals(role) ? "(cash, bank or mobile money account of the channel)"
                : Optional.ofNullable(v.getGlMappings().get(GlRole.valueOf(role))).orElse("(not mapped)");
        out.add(new SimulationResult.Posting(event, role, account, debit, credit));
    }

    private ScheduleCalculator.Input input(ProductVersion v, BigDecimal amount, int tenure, RepaymentFrequency f, BigDecimal rate, LocalDate start) {
        LoanTerms t = v.getLoanTerms();
        return new ScheduleCalculator.Input(amount, tenure, f, t.getInterestMethod(), rate, t.getDaysInYear(), t.getGracePeriods(),
                t.getMoratoriumDays(), start, v.getFees(), scale(v.getCurrency()));
    }

    /** Step-up and due-date options of a product's schedule (BP-22); {@code dueDates} moves dates off weekends and holidays when the product asks for it. */
    public static ScheduleCalculator.Options options(LoanTerms t, java.util.function.UnaryOperator<LocalDate> dueDates) {
        if (t == null) return ScheduleCalculator.Options.NONE;
        return new ScheduleCalculator.Options(Boolean.TRUE.equals(t.getBusinessDayDueDates()) && dueDates != null ? dueDates : java.util.function.UnaryOperator.identity(),
                t.getStepUpPercent(), t.getStepUpEveryPeriods() == null ? 0 : t.getStepUpEveryPeriods());
    }

    static int scale(String currency) {
        try {
            return Math.max(0, Currency.getInstance(currency).getDefaultFractionDigits());
        } catch (IllegalArgumentException e) {
            return 2;
        }
    }

    // ---------------------------------------------------------------- helpers

    private void markEdited(ProductVersion v, AuthContext ctx) {
        v.setEditedBy(ctx.userId());
        v.setEditedAt(LocalDateTime.now());
        v.setSimulatedAt(null);
    }

    private void record(Product product, ProductVersion version, ProductChangeAction action, String before, String after,
                        String comment, AuthContext ctx) {
        ProductChange change = new ProductChange();
        change.setTenantId(product.getTenantId());
        change.setProductId(product.getId());
        change.setVersionNo(version == null ? null : version.getVersionNo());
        change.setAction(action);
        change.setBefore(before);
        change.setAfter(after);
        change.setComment(blankToNull(comment));
        change.setCreatedBy(ctx.userId());
        changeRepository.save(change);
    }

    private String json(ProductVersion v) {
        return jsonMapper.writeValueAsString(toRequest(v));
    }

    private String baseCurrency(UUID tenantId) {
        try {
            String currency = tenantService.getSettings(tenantId).getBaseCurrency();
            if (currency != null) return currency;
        } catch (AfriException e) {
            // no settings yet
        }
        throw new AfriException("Give the product currency (the institution has no base currency set)", ResponseEnum.VALIDATION_ERROR);
    }

    private ProductResponse response(Product p) {
        List<ProductVersion> versions = versionRepository.findByProductIdOrderByVersionNoDesc(p.getId());
        LocalDate today = LocalDate.now();
        Integer current = versions.stream().filter(v -> v.isEffectiveOn(today)).map(ProductVersion::getVersionNo).findFirst().orElse(null);
        return new ProductResponse(p.getId(), p.getCode(), p.getName(), p.getDescription(), p.getFamily(), p.getCategory(), p.getStatus(),
                p.isActive() ? current : null, versions.stream().map(VersionSummary::from).toList(), p.getRetiredAt(), p.getRetireReason());
    }

    /** The version's content as an editable request (used to copy versions and to record changes). */
    static VersionRequest toRequest(ProductVersion v) {
        return new VersionRequest(v.getCurrency(), copy(v.getLoanTerms()), copy(v.getSavingsTerms()), new TreeSet<>(v.getRepaymentFrequencies()),
                new ArrayList<>(v.getAllocationOrder()), v.getPrepaymentBehaviour(),
                v.getFees().stream().map(f -> new ProductFee(f.getCode(), f.getType(), f.getBasis(), f.getValue(), f.getChargeTime(), f.getTaxRate(), f.getEirIncluded(),
                        f.getChannels())).toList(),
                v.getPenalties().stream().map(p -> new ProductPenalty(p.getTriggerDpd(), p.getBasis(), p.getValue(), p.getFrequency(), p.getCap(), p.getGraceDays())).toList(),
                new TreeSet<>(v.getEligibleCustomerTypes()), new TreeSet<>(v.getEligibleSegments()), v.getMinAge(), v.getMaxAge(), v.getMinKycTier(),
                v.getMinLoanCycle(), v.getMaxLoanCycle(), v.getMinSavingsRatioPercent(), v.getMinScore(),
                new TreeSet<>(v.getAvailableOrgUnitIds()), new TreeSet<>(v.getRequiredDocuments()), new TreeMap<>(v.getGlMappings()), copy(v.getSharia()));
    }

    static VersionResponse toResponse(ProductVersion v, Product p) {
        VersionRequest c = toRequest(v);
        VersionResponse r = new VersionResponse();
        r.setId(v.getId());
        r.setProductId(p.getId());
        r.setProductCode(p.getCode());
        r.setFamily(p.getFamily());
        r.setCategory(p.getCategory());
        r.setProductName(p.getName());
        r.setVersionNo(v.getVersionNo());
        r.setStatus(v.getStatus());
        r.setEffectiveFrom(v.getEffectiveFrom());
        r.setEffectiveTo(v.getEffectiveTo());
        r.setCurrency(c.getCurrency());
        r.setLoanTerms(c.getLoanTerms());
        r.setSavingsTerms(c.getSavingsTerms());
        r.setRepaymentFrequencies(c.getRepaymentFrequencies());
        r.setAllocationOrder(c.getAllocationOrder());
        r.setPrepaymentBehaviour(c.getPrepaymentBehaviour());
        r.setFees(c.getFees());
        r.setPenalties(c.getPenalties());
        r.setEligibleCustomerTypes(c.getEligibleCustomerTypes());
        r.setEligibleSegments(c.getEligibleSegments());
        r.setMinAge(c.getMinAge());
        r.setMaxAge(c.getMaxAge());
        r.setMinKycTier(c.getMinKycTier());
        r.setMinLoanCycle(c.getMinLoanCycle());
        r.setMaxLoanCycle(c.getMaxLoanCycle());
        r.setMinSavingsRatioPercent(c.getMinSavingsRatioPercent());
        r.setMinScore(c.getMinScore());
        r.setAvailableOrgUnitIds(c.getAvailableOrgUnitIds());
        r.setRequiredDocuments(c.getRequiredDocuments());
        r.setGlMappings(c.getGlMappings());
        r.setSharia(c.getSharia());
        r.setEditedBy(v.getEditedBy());
        r.setEditedAt(v.getEditedAt());
        r.setSimulatedAt(v.getSimulatedAt());
        r.setSubmittedBy(v.getSubmittedBy());
        r.setSubmittedAt(v.getSubmittedAt());
        r.setApprovedBy(v.getApprovedBy());
        r.setApprovedAt(v.getApprovedAt());
        r.setReviewComment(v.getReviewComment());
        return r;
    }

    private static ShariaTerms copy(ShariaTerms t) {
        return t == null || t.getContractType() == null ? null : new ShariaTerms(t.getContractType(), t.getApprovalRef(), t.getApprovedOn(), t.getApprovalFileId());
    }

    private static LoanTerms copy(LoanTerms t) {
        return t == null ? null : new LoanTerms(t.getMinAmount(), t.getMaxAmount(), t.getMinTenure(), t.getMaxTenure(), t.getInterestMethod(),
                t.getMinRate(), t.getMaxRate(), t.getDefaultRate(), t.getDaysInYear(), t.getGracePeriods(), t.getMoratoriumDays(),
                t.getGuarantorsRequired(), t.getCollateralRequired(), t.getBusinessDayDueDates(), t.getStepUpPercent(), t.getStepUpEveryPeriods(), t.getTranchesAllowed(), t.getFieldVerificationRequired());
    }

    private static SavingsTerms copy(SavingsTerms t) {
        return t == null ? null : new SavingsTerms(t.getMinOpeningBalance(), t.getMinBalance(), t.getInterestRate(), t.getInterestBalanceBasis(),
                t.getInterestPostingFrequency(), t.getWithholdingTaxRate(), t.getWithdrawalsAllowed(), t.getMaxWithdrawalsPerMonth(),
                t.getMaxWithdrawalAmount(), t.getMinTermMonths(), t.getMaxTermMonths(), t.getEarlyWithdrawalPenaltyRate(), t.getDormancyMonths());
    }

    private Product find(UUID productId, AuthContext ctx) {
        // Another institution's product is "not found", so its existence is not revealed
        return productRepository.findByIdAndTenantId(productId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Product not found", ResponseEnum.NOT_FOUND));
    }

    private Product findActive(UUID productId, AuthContext ctx) {
        Product product = find(productId, ctx);
        if (!product.isActive()) {
            throw new AfriException(product.getName() + " is retired", ResponseEnum.VALIDATION_ERROR);
        }
        return product;
    }

    private ProductVersion findVersion(Product product, int versionNo) {
        return versionRepository.findByProductIdAndVersionNo(product.getId(), versionNo)
                .orElseThrow(() -> new AfriException("Version " + versionNo + " not found", ResponseEnum.NOT_FOUND));
    }

    private ProductVersion findInReview(Product product, int versionNo) {
        ProductVersion version = findVersion(product, versionNo);
        if (version.getStatus() != VersionStatus.IN_REVIEW) {
            throw new AfriException("Version " + versionNo + " is " + version.getStatus() + ", not waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        return version;
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Products belong to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }

    private static <T> void replace(Collection<T> target, Collection<T> source) {
        target.clear();
        if (source != null) {
            source.stream().filter(Objects::nonNull).forEach(target::add);
        }
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
