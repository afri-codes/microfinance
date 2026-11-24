package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.loans.entities.Loan;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.entities.TopUpOffer;
import tz.com.microfinace.loans.repositories.LoanRepository;
import tz.com.microfinace.loans.repositories.TopUpOfferRepository;
import tz.com.microfinace.notification.entities.MessageStatus;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.Notifier;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

import static tz.com.microfinace.loans.services.LoanApplicationServiceImpl.requireTenant;

/**
 * Pre-approved top-up campaigns (BP-25 step 2): every active loan that passes the top-up rules gets an offer up to a
 * share of its original principal, by SMS where the customer gave marketing consent. The offer is a ceiling, not an
 * approval: the top-up still goes through the normal application.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TopUpCampaignService {
    private final LoanRepository loanRepository;
    private final TopUpOfferRepository offerRepository;
    private final TopUpService topUpService;
    private final Notifier notifier;

    public record CampaignRequest(BigDecimal maxPercentOfPrincipal, Integer validDays, List<UUID> branchIds, UUID productId, Boolean dryRun) {
        public CampaignRequest {
            dryRun = Boolean.TRUE.equals(dryRun);
        }
    }

    public record Result(String campaign, int loansChecked, int eligible, int sent, int notSent, int alreadyOffered, List<TopUpOffer> offers) {
    }

    @Transactional
    public Result run(CampaignRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        BigDecimal percent = r == null || r.maxPercentOfPrincipal() == null ? new BigDecimal("150") : r.maxPercentOfPrincipal();
        if (percent.compareTo(new BigDecimal("100")) <= 0 || percent.compareTo(new BigDecimal("300")) > 0) {
            throw new AfriException("The ceiling is above 100% and at most 300% of the original principal", ResponseEnum.VALIDATION_ERROR);
        }
        int days = r == null || r.validDays() == null ? 30 : r.validDays();
        if (days < 1 || days > 90) throw new AfriException("An offer is valid 1 to 90 days", ResponseEnum.VALIDATION_ERROR);
        Set<UUID> branches = r == null || r.branchIds() == null ? Set.of() : new HashSet<>(r.branchIds());
        LocalDate today = LocalDate.now(), until = today.plusDays(days);
        String campaign = DocumentNumbers.next("TC", no -> false);
        int checked = 0, eligible = 0, sent = 0, notSent = 0, already = 0;
        List<TopUpOffer> offers = new ArrayList<>();
        for (Loan l : loanRepository.findByTenantIdAndStatus(tenantId, LoanStatus.ACTIVE)) {
            if (!branches.isEmpty() && !branches.contains(l.getBranchId())) continue;
            if (r != null && r.productId() != null && !r.productId().equals(l.getProductId())) continue;
            checked++;
            TopUpService.Eligibility e = topUpService.eligibility(l);
            if (!e.eligible()) continue;
            eligible++;
            if (offerRepository.existsByTenantIdAndLoanIdAndStatusInAndExpiresOnGreaterThanEqual(tenantId, l.getId(),
                    EnumSet.of(TopUpOffer.Status.SENT, TopUpOffer.Status.NOT_SENT), today)) {
                already++;
                continue;
            }
            BigDecimal max = l.getPrincipal().multiply(percent).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN)
                    .divide(BigDecimal.valueOf(1000), 0, RoundingMode.DOWN).multiply(BigDecimal.valueOf(1000)); // round down to a thousand
            TopUpOffer o = new TopUpOffer();
            o.setTenantId(tenantId);
            o.setCampaign(campaign);
            o.setLoanId(l.getId());
            o.setLoanNo(l.getLoanNo());
            o.setCustomerId(l.getCustomerId());
            o.setMaxAmount(max);
            o.setCurrency(l.getCurrency());
            o.setExpiresOn(until);
            o.setCreatedBy(ctx.userId());
            if (r != null && r.dryRun()) {
                o.setStatus(TopUpOffer.Status.NOT_SENT);
                o.setNote("dry run");
                offers.add(o);
                continue;
            }
            var m = notifier.notify(tenantId, l.getCustomerId(), NotificationEvent.TOP_UP_OFFER, "TOP_UP_OFFER:" + campaign + ":" + l.getId(), Map.of(
                    "loanNo", l.getLoanNo(), "maxAmount", String.format("%,.0f", max), "currency", l.getCurrency(), "expiresOn", until.toString()));
            boolean out = m.isPresent() && m.get().getStatus() == MessageStatus.QUEUED;
            o.setStatus(out ? TopUpOffer.Status.SENT : TopUpOffer.Status.NOT_SENT);
            o.setNote(out ? null : m.map(x -> x.getReason()).orElse("not recorded"));
            if (out) sent++; else notSent++;
            offers.add(offerRepository.save(o));
        }
        log.info("TOP_UP_CAMPAIGN {}: {} loans checked, {} eligible, {} sent, {} not sent, {} already offered", campaign, checked, eligible, sent, notSent, already);
        return new Result(campaign, checked, eligible, sent, notSent, already, offers);
    }

    @Transactional(readOnly = true)
    public List<TopUpOffer> offers(String campaign, AuthContext ctx) {
        return offerRepository.findByTenantIdAndCampaignOrderByLoanNo(requireTenant(ctx), campaign);
    }

    /** The customer's pre-approved offers still open (BP-42 apply/top-up). */
    @Transactional(readOnly = true)
    public List<TopUpOffer> openOffersOf(UUID tenantId, UUID customerId) {
        return offerRepository.findByTenantIdAndCustomerIdAndStatusAndExpiresOnGreaterThanEqual(tenantId, customerId, TopUpOffer.Status.SENT, LocalDate.now());
    }
}
