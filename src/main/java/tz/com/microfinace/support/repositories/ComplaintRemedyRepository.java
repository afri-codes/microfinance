package tz.com.microfinace.support.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.support.entities.ComplaintRemedy;

import java.util.List;
import java.util.UUID;

public interface ComplaintRemedyRepository extends JpaRepository<ComplaintRemedy, UUID> {
    List<ComplaintRemedy> findByComplaintIdOrderByCreatedAt(UUID complaintId);
}
