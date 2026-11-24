package tz.com.microfinace.consolidation.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.consolidation.entities.GroupClose;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GroupCloseRepository extends JpaRepository<GroupClose, UUID> {
    Optional<GroupClose> findByGroupIdAndPeriod(UUID groupId, String period);

    List<GroupClose> findByGroupIdOrderByPeriodDesc(UUID groupId);
}
