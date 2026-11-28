package tz.com.microfinace.channelGateway.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.channelGateway.entities.IvrCall;

import java.util.Optional;
import java.util.UUID;

public interface IvrCallRepository extends JpaRepository<IvrCall, UUID> {
    Optional<IvrCall> findBySessionId(String sessionId);
}
