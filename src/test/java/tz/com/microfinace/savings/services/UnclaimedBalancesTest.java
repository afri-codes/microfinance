package tz.com.microfinace.savings.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.ProductCategory;
import tz.com.microfinace.savings.entities.*;
import tz.com.microfinace.savings.repositories.UnclaimedItemRepository;
import tz.com.microfinace.savings.repositories.UnclaimedRunRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UnclaimedBalancesTest {
    private final SavingsFixture f = new SavingsFixture();
    private final AuthContext compliance = new AuthContext(UUID.randomUUID(), f.tenantId, null, "ADMIN"), finance = new AuthContext(UUID.randomUUID(), f.tenantId, null, "ADMIN");
    private final Map<UUID, UnclaimedRun> runs = new LinkedHashMap<>();
    private final Map<UUID, UnclaimedItem> items = new LinkedHashMap<>();
    private final UnclaimedBalances service;
    private final VersionResponse product = f.product(ProductCategory.VOLUNTARY_SAVINGS, SavingsFixture.terms("0", null, "0"));

    UnclaimedBalancesTest() {
        UnclaimedRunRepository rr = mock(UnclaimedRunRepository.class);
        when(rr.save(any())).thenAnswer(i -> { UnclaimedRun r = i.getArgument(0); if (r.getId() == null) r.setId(UUID.randomUUID()); runs.put(r.getId(), r); return r; });
        when(rr.findByIdAndTenantId(any(), eq(f.tenantId))).thenAnswer(i -> Optional.ofNullable(runs.get(i.getArgument(0))));
        when(rr.existsByTenantIdAndStatus(any(), any())).thenAnswer(i -> runs.values().stream().anyMatch(r -> r.getStatus() == i.getArgument(1)));
        when(rr.findByTenantIdOrderByCreatedAtDesc(any())).thenAnswer(i -> new ArrayList<>(runs.values()));
        UnclaimedItemRepository ir = mock(UnclaimedItemRepository.class);
        when(ir.save(any())).thenAnswer(i -> { UnclaimedItem x = i.getArgument(0); if (x.getId() == null) x.setId(UUID.randomUUID()); items.put(x.getId(), x); return x; });
        when(ir.findById(any())).thenAnswer(i -> Optional.ofNullable(items.get(i.getArgument(0))));
        when(ir.findByRunIdOrderByAccountNo(any())).thenAnswer(i -> items.values().stream().filter(x -> x.getRunId().equals(i.getArgument(0))).toList());
        when(ir.findByAccountIdAndStatusIn(any(), any())).thenAnswer(i -> items.values().stream()
                .filter(x -> x.getAccountId().equals(i.getArgument(0)) && ((Collection<?>) i.getArgument(1)).contains(x.getStatus())).toList());
        service = new UnclaimedBalances(rr, ir, f.accountRepository, f.holdRepository, f.book, f.productCatalog, f.postingService, mock(GlAccountDirectory.class));
    }

    private SavingsAccount dormant(String no, String balance, int quietMonths) {
        SavingsAccount a = new SavingsAccount();
        a.setTenantId(f.tenantId);
        a.setAccountNo(no);
        a.setCustomerId(UUID.randomUUID());
        a.setBranchId(f.branch);
        a.setProductId(product.getProductId());
        a.setProductVersionId(product.getId());
        a.setCurrency("TZS");
        a.setStatus(SavingsAccountStatus.DORMANT);
        a.setLedgerBalance(new BigDecimal(balance));
        a.setLastCustomerActivityOn(LocalDate.now().minusMonths(quietMonths));
        return f.accountRepository.save(a);
    }

    @Test
    void longDormantBalancesMoveToUnclaimedOnComplianceSignOffAndArePaidOver() {
        SavingsAccount old = dormant("SA-OLD", "75000", 70), recent = dormant("SA-NEW", "50000", 20), held = dormant("SA-HELD", "30000", 80);
        SavingsHold h = new SavingsHold();
        h.setAccountId(held.getId());
        h.setStatus(HoldStatus.ACTIVE);
        h.setType(HoldType.HOLD);
        f.holdRepository.save(h);

        UnclaimedBalances.RunView v = service.prepare(new UnclaimedBalances.RunRequest(null, 60, "Bank of Tanzania"), finance);
        assertThat(v.items()).extracting(UnclaimedItem::getAccountNo).containsExactlyInAnyOrder("SA-OLD", "SA-HELD");
        assertThat(v.includedByCurrency()).containsEntry("TZS", new BigDecimal("75000"));
        assertThatThrownBy(() -> service.signOff(v.run().getId(), finance)).hasMessageContaining("cannot approve a change you made");
        service.signOff(v.run().getId(), compliance);

        assertThat(old.getStatus()).isEqualTo(SavingsAccountStatus.CLOSED);
        assertThat(old.getLedgerBalance()).isZero();
        assertThat(recent.getStatus()).isEqualTo(SavingsAccountStatus.DORMANT);
        assertThat(service.balancesByLedgerAccount(f.tenantId)).containsEntry("2560|TZS", new BigDecimal("75000"));
        assertThat(f.postings.get(f.postings.size() - 1).lines()).anyMatch(l -> "2560".equals(l.accountCode()) && new BigDecimal("75000").compareTo(l.credit()) == 0);

        service.remit(v.run().getId(), new UnclaimedBalances.Remittance(LocalDate.now(), "BOT-REF-9"), finance);
        assertThat(service.balancesByLedgerAccount(f.tenantId)).isEmpty();
        assertThat(f.allPostingsBalance()).isTrue();
        UnclaimedItem item = items.values().stream().filter(i -> i.getAccountNo().equals("SA-OLD")).findFirst().orElseThrow();
        assertThatThrownBy(() -> service.restore(item.getId(), "Came back with ID", finance)).hasMessageContaining("claims it there");
    }

    @Test
    void aCustomerWhoComesBackBeforeTheRemittanceGetsTheBalanceBack() {
        SavingsAccount old = dormant("SA-OLD", "75000", 70);
        UnclaimedBalances.RunView v = service.prepare(new UnclaimedBalances.RunRequest(null, 60, "Bank of Tanzania"), finance);
        service.signOff(v.run().getId(), compliance);
        UnclaimedItem item = v.items().get(0);
        assertThatThrownBy(() -> service.restore(item.getId(), "ID checked", compliance)).hasMessageContaining("cannot approve a change you made");
        service.restore(item.getId(), "Customer came with national ID", finance);
        assertThat(old.getStatus()).isEqualTo(SavingsAccountStatus.ACTIVE);
        assertThat(old.getLedgerBalance()).isEqualByComparingTo("75000");
        assertThat(service.balancesByLedgerAccount(f.tenantId)).isEmpty();
    }
}
