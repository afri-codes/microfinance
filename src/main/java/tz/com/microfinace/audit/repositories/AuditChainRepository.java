package tz.com.microfinace.audit.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.audit.entities.AuditChain;

public interface AuditChainRepository extends JpaRepository<AuditChain, String> {
}
