package tz.com.microfinace.groups.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import tz.com.microfinace.groups.entities.GroupFundEntry;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface GroupFundEntryRepository extends JpaRepository<GroupFundEntry, UUID> {
    @Query("select coalesce(sum(e.amount), 0) from GroupFundEntry e where e.groupId = ?1 and e.fund = ?2")
    BigDecimal balance(UUID groupId, GroupFundEntry.Fund fund);

    @Query("select e.currency, coalesce(sum(e.amount), 0) from GroupFundEntry e where e.tenantId = ?1 group by e.currency")
    List<Object[]> totalsByCurrency(UUID tenantId);

    List<GroupFundEntry> findByGroupIdOrderByCreatedAtDesc(UUID groupId);
}
