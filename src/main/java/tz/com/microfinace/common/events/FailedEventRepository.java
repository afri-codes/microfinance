package tz.com.microfinace.common.events;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FailedEventRepository extends JpaRepository<FailedEvent, UUID> {
    List<FailedEvent> findTop500ByStatusOrderByCreatedAt(FailedEvent.Status status);
}
