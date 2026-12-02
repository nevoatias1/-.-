package com.eventshare.repository;

import com.eventshare.model.Guest;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GuestRepository extends JpaRepository<Guest, UUID> {
    Optional<Guest> findByEventIdAndDeviceToken(UUID eventId, String deviceToken);

    long countByEventId(UUID eventId);
    long countByEventIdAndEmailIsNotNull(UUID eventId);
    long countByEventIdAndAlbumSentAtIsNotNull(UUID eventId);

    @Query("""
            select g.id from Guest g
            where g.event.id = :eventId and g.email is not null and g.albumSentAt is null
            order by g.createdAt, g.id
            """)
    List<UUID> unsentAlbumRecipients(@Param("eventId") UUID eventId);

    @Query(value = "select g.* from guests g where g.id = :id for no key update of g", nativeQuery = true)
    Optional<Guest> lockAlbumRecipient(@Param("id") UUID id);

    // Lock only the guest after the caller has locked its event.
    @Query(value = """
            select g.* from guests g
            where g.event_id = :eventId and g.device_token = :deviceToken
            for no key update of g
            """, nativeQuery = true)
    Optional<Guest> findForUpdateByEventIdAndDeviceToken(@Param("eventId") UUID eventId,
                                                        @Param("deviceToken") String deviceToken);
}
