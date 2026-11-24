package tz.com.microfinace.cash.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.cash.entities.*;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TillSessionRepository extends JpaRepository<TillSession, UUID> {
    Optional<TillSession> findByIdAndTenantId(UUID id, UUID tenantId);

    List<TillSession> findByTillIdAndStatusIn(UUID tillId, Collection<SessionStatus> statuses);

    List<TillSession> findByTenantIdAndTellerUserIdAndStatus(UUID tenantId, UUID tellerUserId, SessionStatus status);

    List<TillSession> findByTenantIdAndStatusInOrderByBusinessDate(UUID tenantId, Collection<SessionStatus> statuses);

    List<TillSession> findByTillIdOrderByBusinessDateDesc(UUID tillId);
}
