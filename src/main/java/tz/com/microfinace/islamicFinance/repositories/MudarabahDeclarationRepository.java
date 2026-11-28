package tz.com.microfinace.islamicFinance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.islamicFinance.entities.MudarabahDeclaration;

import java.util.List;
import java.util.UUID;

public interface MudarabahDeclarationRepository extends JpaRepository<MudarabahDeclaration, UUID> {
    List<MudarabahDeclaration> findByContractIdOrderByPeriod(UUID contractId);

    boolean existsByContractIdAndPeriod(UUID contractId, String period);
}
