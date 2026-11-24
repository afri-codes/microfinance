package tz.com.microfinace.kyc.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.kyc.entities.WatchlistEntry;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WatchlistEntryRepository extends JpaRepository<WatchlistEntry, UUID> {
    String OWN = "(w.tenantId = :tenantId or (:tenantId is null and w.tenantId is null))";

    /** Lists an institution is screened against: the global ones plus its own. */
    @Query("select w from WatchlistEntry w where w.tenantId is null or w.tenantId = :tenantId")
    List<WatchlistEntry> findApplicable(@Param("tenantId") UUID tenantId);

    /** Entries the caller manages: the platform's global lists, or the institution's own list. */
    @Query("select w from WatchlistEntry w where " + OWN + " and (:listName is null or w.listName = :listName)")
    Page<WatchlistEntry> findOwn(@Param("tenantId") UUID tenantId, @Param("listName") String listName, Pageable pageable);

    @Query("select w from WatchlistEntry w where w.id = :id and " + OWN)
    Optional<WatchlistEntry> findOwn(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    /** The same person already on the same list, in the same scope (global when tenantId is null). */
    @org.springframework.data.jpa.repository.Query("select count(e) > 0 from WatchlistEntry e where ((:t is null and e.tenantId is null) or e.tenantId = :t)"
            + " and e.listName = :list and lower(e.fullName) = lower(:name) and coalesce(e.idNumber, '') = coalesce(:id, '')"
            + " and (e.dateOfBirth = :dob or (e.dateOfBirth is null and cast(:dob as date) is null))")
    boolean alreadyListed(@org.springframework.data.repository.query.Param("t") java.util.UUID tenantId, @org.springframework.data.repository.query.Param("list") String listName,
                          @org.springframework.data.repository.query.Param("name") String fullName, @org.springframework.data.repository.query.Param("id") String idNumber,
                          @org.springframework.data.repository.query.Param("dob") java.time.LocalDate dateOfBirth);
}
