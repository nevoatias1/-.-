package com.eventshare.repository;

import com.eventshare.model.Photo;
import com.eventshare.model.PhotoStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PhotoRepository extends JpaRepository<Photo, UUID> {
    long countByEventId(UUID eventId);
    long countByEventIdAndGuestIdAndDeletedFalse(UUID eventId, UUID guestId);
    long countByEventIdAndGuestIdAndStatusAndDeletedFalse(UUID eventId, UUID guestId, PhotoStatus status);
    long countByEventIdAndStatusAndDeletedFalse(UUID eventId, PhotoStatus status);
    Optional<Photo> findByIdAndEventIdAndStatus(UUID id, UUID eventId, PhotoStatus status);

    @EntityGraph(attributePaths = "guest")
    Slice<Photo> findByEventIdAndStatus(UUID eventId, PhotoStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "guest")
    Slice<Photo> findByEventIdAndStatusAndDeletedFalse(UUID eventId, PhotoStatus status, Pageable pageable);

    @Modifying
    @Query("""
            update Photo p set p.status = com.eventshare.model.PhotoStatus.READY, p.storageId = :storageId, p.url = :url
            where p.id = :id and p.status = com.eventshare.model.PhotoStatus.PENDING
            """)
    int completePending(UUID id, String storageId, String url);

    @Modifying
    @Query("delete from Photo p where p.id = :id and p.status = com.eventshare.model.PhotoStatus.PENDING")
    int deletePending(UUID id);

    @Modifying
    @Query("delete from Photo p where p.status = com.eventshare.model.PhotoStatus.PENDING and p.createdAt < :cutoff")
    int deleteStalePending(Instant cutoff);

    @Query("""
            select p.id as id, p.storageId as storageId, p.url as url, g.name as guestName
            from Photo p join p.guest g
            where p.event.id = :eventId and p.deleted = false and p.id > :after
              and p.status = com.eventshare.model.PhotoStatus.READY
            order by p.id
            """)
    List<ArchivePhoto> archiveBatch(@Param("eventId") UUID eventId, @Param("after") UUID after, Pageable pageable);

    interface ArchivePhoto {
        UUID getId();
        String getStorageId();
        String getUrl();
        String getGuestName();
    }
}
