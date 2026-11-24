package tz.com.microfinace.channelGateway.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.channelGateway.entities.UssdServiceCode;

import java.util.Optional;
import java.util.UUID;

public interface UssdServiceCodeRepository extends JpaRepository<UssdServiceCode, UUID> {
    Optional<UssdServiceCode> findByServiceCode(String serviceCode);
}
