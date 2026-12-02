package com.eventshare.repository;

import com.eventshare.model.Photo;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PhotoRepository extends JpaRepository<Photo, UUID> {
    long countByEventId(UUID eventId);
    long countByEventIdAndGuestIdAndDeletedFalse(UUID eventId, UUID guestId);
    long countByEventIdAndDeletedFalse(UUID eventId);
    Optional<Photo> findByIdAndEventId(UUID id, UUID eventId);

    @EntityGraph(attributePaths = "guest")
    Slice<Photo> findByEventId(UUID eventId, Pageable pageable);

    @Query("""
            select p.id as id, p.storageId as storageId, p.url as url, g.name as guestName
            from Photo p join p.guest g
            where p.event.id = :eventId and p.deleted = false and p.id > :after
            order by p.id
            """)
    List<ArchivePhoto> archiveBatch(@Param("eventId") UUID eventId, @Param("after") UUID after, Pageable pageable);

    interface ArchivePhoto {
        UUID getId();
        String getStorageId();
        String getUrl();
        String getGuestName();
    }

    @EntityGraph(attributePaths = "guest")
    Slice<Photo> findByEventIdAndDeletedFalse(UUID eventId, Pageable pageable);
}
