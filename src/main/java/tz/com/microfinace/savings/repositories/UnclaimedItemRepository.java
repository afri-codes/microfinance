package tz.com.microfinace.savings.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.savings.entities.UnclaimedItem;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface UnclaimedItemRepository extends JpaRepository<UnclaimedItem, UUID> {
    List<UnclaimedItem> findByRunIdOrderByAccountNo(UUID runId);

    List<UnclaimedItem> findByAccountIdAndStatusIn(UUID accountId, Collection<UnclaimedItem.Status> statuses);
}
