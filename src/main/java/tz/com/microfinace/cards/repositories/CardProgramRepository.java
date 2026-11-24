package tz.com.microfinace.cards.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.cards.entities.CardProgram;

import java.util.Optional;
import java.util.UUID;

public interface CardProgramRepository extends JpaRepository<CardProgram, UUID> {
    Optional<CardProgram> findByTenantId(UUID tenantId);
}
