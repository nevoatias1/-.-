ALTER TABLE events
    ADD COLUMN greeting text,
    ADD COLUMN cover_storage_id varchar(255),
    ADD COLUMN cover_url varchar(2048),
    ADD CONSTRAINT ck_events_greeting_length CHECK (char_length(greeting) <= 300),
    ADD CONSTRAINT ck_events_cover_pair CHECK ((cover_storage_id IS NULL) = (cover_url IS NULL));
