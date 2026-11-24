package tz.com.microfinace.socialPerformance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.socialPerformance.entities.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ClimateTagRepository extends JpaRepository<ClimateTag, UUID> {
    Optional<ClimateTag> findByTenantIdAndSubjectTypeAndSubjectId(UUID tenantId, ClimateTag.SubjectType type, UUID subjectId);
    List<ClimateTag> findByTenantIdAndSubjectType(UUID tenantId, ClimateTag.SubjectType type);
}
