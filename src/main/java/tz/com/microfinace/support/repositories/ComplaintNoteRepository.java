package tz.com.microfinace.support.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.support.entities.ComplaintNote;

import java.util.List;
import java.util.UUID;

public interface ComplaintNoteRepository extends JpaRepository<ComplaintNote, UUID> {
    List<ComplaintNote> findByComplaintIdOrderByCreatedAt(UUID complaintId);
}
