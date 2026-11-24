package tz.com.microfinace.groups.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.groups.entities.GroupMeeting;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GroupMeetingRepository extends JpaRepository<GroupMeeting, UUID> {
    Optional<GroupMeeting> findByIdAndTenantId(UUID id, UUID tenantId);

    List<GroupMeeting> findByGroupIdOrderByMeetingDateDesc(UUID groupId);

    List<GroupMeeting> findByGroupIdAndKindOrderByMeetingDateDesc(UUID groupId, GroupMeeting.Kind kind);

    boolean existsByGroupIdAndMeetingDateAndKind(UUID groupId, LocalDate date, GroupMeeting.Kind kind);

    boolean existsByTenantIdAndMeetingNo(UUID tenantId, String meetingNo);

    List<GroupMeeting> findByTenantIdAndStatusIn(UUID tenantId, java.util.Collection<GroupMeeting.Status> statuses);
}
