package tz.com.microfinace.fieldOps.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.fieldOps.entities.StaffTransfer;

import java.util.List;
import java.util.UUID;

@Repository
public interface StaffTransferRepository extends JpaRepository<StaffTransfer, UUID> {
    List<StaffTransfer> findByStaffProfileIdOrderByCreatedAtDesc(UUID staffProfileId);
}
