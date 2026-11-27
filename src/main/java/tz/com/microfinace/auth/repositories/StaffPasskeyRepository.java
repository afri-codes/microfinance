package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.auth.entities.StaffPasskey;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StaffPasskeyRepository extends JpaRepository<StaffPasskey, UUID> {
    List<StaffPasskey> findByUserId(UUID userId);

    Optional<StaffPasskey> findByCredentialId(String credentialId);
}
