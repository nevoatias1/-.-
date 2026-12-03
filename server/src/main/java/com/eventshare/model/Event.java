package com.eventshare.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.Check;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

@Entity
@Table(name = "events", uniqueConstraints = @UniqueConstraint(name = "uk_events_public_slug", columnNames = "public_slug"),
        indexes = {
                @Index(name = "idx_events_owner", columnList = "owner_id"),
                @Index(name = "idx_events_status", columnList = "status")
        })
@Check(constraints = "upload_limit_per_guest > 0")
public class Event {
    private static final SecureRandom RANDOM = new SecureRandom();

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(name = "event_date", nullable = false)
    private LocalDate eventDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EventStatus status = EventStatus.DRAFT;

    @Column(name = "public_slug", nullable = false, length = 64)
    private String publicSlug;

    @Column(name = "upload_limit_per_guest", nullable = false)
    private int uploadLimitPerGuest = 15;

    @Column(name = "opens_at")
    private OffsetDateTime opensAt;

    @Column(name = "closes_at")
    private OffsetDateTime closesAt;

    @Column(columnDefinition = "text")
    private String greeting;

    @Column(name = "cover_storage_id", length = 255)
    private String coverStorageId;

    @Column(name = "cover_url", length = 2048)
    private String coverUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (publicSlug == null || publicSlug.isBlank()) {
            byte[] bytes = new byte[24];
            RANDOM.nextBytes(bytes);
            publicSlug = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        }
    }

    public UUID getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public LocalDate getEventDate() { return eventDate; }
    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }
    public EventStatus getStatus() { return status; }
    public void setStatus(EventStatus status) { this.status = status; }
    public String getPublicSlug() { return publicSlug; }
    public int getUploadLimitPerGuest() { return uploadLimitPerGuest; }
    public void setUploadLimitPerGuest(int uploadLimitPerGuest) { this.uploadLimitPerGuest = uploadLimitPerGuest; }
    public OffsetDateTime getOpensAt() { return opensAt; }
    public void setOpensAt(OffsetDateTime opensAt) { this.opensAt = opensAt; }
    public OffsetDateTime getClosesAt() { return closesAt; }
    public void setClosesAt(OffsetDateTime closesAt) { this.closesAt = closesAt; }
    public String getGreeting() { return greeting; }
    public void setGreeting(String greeting) { this.greeting = greeting; }
    public String getCoverStorageId() { return coverStorageId; }
    public String getCoverUrl() { return coverUrl; }
    public void setCover(String storageId, String url) {
        this.coverStorageId = storageId;
        this.coverUrl = url;
    }
    public Instant getCreatedAt() { return createdAt; }
}
