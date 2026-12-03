package com.eventshare.repository;

import com.eventshare.model.Event;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface EventRepository extends JpaRepository<Event, UUID> {
    boolean existsByIdAndCoverStorageId(UUID id, String coverStorageId);

    boolean existsByPublicSlug(String publicSlug);
    Optional<Event> findByPublicSlug(String publicSlug);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Event> findForUpdateByPublicSlug(String publicSlug);

    List<Event> findAllByOrderByCreatedAtDescIdAsc();
    List<Event> findAllByOwnerIdOrderByCreatedAtDescIdAsc(UUID ownerId);
    Optional<Event> findByIdAndOwnerId(UUID id, UUID ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Event> findForUpdateById(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Event> findForUpdateByIdAndOwnerId(UUID id, UUID ownerId);
}
