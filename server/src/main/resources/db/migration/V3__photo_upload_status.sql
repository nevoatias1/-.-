ALTER TABLE photos
    ADD COLUMN status varchar(20) NOT NULL DEFAULT 'READY',
    ALTER COLUMN storage_id DROP NOT NULL,
    ALTER COLUMN url DROP NOT NULL,
    ADD CONSTRAINT photos_upload_state_check CHECK (
        (status = 'PENDING' AND storage_id IS NULL AND url IS NULL AND NOT deleted)
        OR (status = 'READY' AND storage_id IS NOT NULL AND url IS NOT NULL)
    );

CREATE INDEX idx_photos_pending_created ON photos (created_at) WHERE status = 'PENDING';
