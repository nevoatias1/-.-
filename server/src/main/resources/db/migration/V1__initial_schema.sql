CREATE TABLE users (
    id uuid PRIMARY KEY,
    created_at timestamp(6) with time zone NOT NULL,
    email varchar(320) NOT NULL,
    enabled boolean NOT NULL,
    password_hash varchar(100) NOT NULL,
    role varchar(20) NOT NULL,
    CONSTRAINT users_role_check CHECK (role IN ('SUPER_ADMIN', 'HOST')),
    CONSTRAINT uk_users_email UNIQUE (email)
);

CREATE TABLE events (
    id uuid PRIMARY KEY,
    closes_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone NOT NULL,
    event_date date NOT NULL,
    name varchar(160) NOT NULL,
    opens_at timestamp(6) with time zone,
    public_slug varchar(64) NOT NULL,
    status varchar(20) NOT NULL,
    upload_limit_per_guest integer NOT NULL,
    owner_id uuid NOT NULL,
    CONSTRAINT events_status_check CHECK (status IN ('DRAFT', 'OPEN', 'CLOSED')),
    CONSTRAINT events_upload_limit_per_guest_check CHECK (upload_limit_per_guest > 0),
    CONSTRAINT uk_events_public_slug UNIQUE (public_slug),
    CONSTRAINT fk96020fdrh2ek9xdmoe9of7tdy FOREIGN KEY (owner_id) REFERENCES users (id)
);

CREATE TABLE guests (
    id uuid PRIMARY KEY,
    created_at timestamp(6) with time zone NOT NULL,
    device_token varchar(128) NOT NULL,
    email varchar(320),
    name varchar(160) NOT NULL,
    event_id uuid NOT NULL,
    album_sent_at timestamp(6) with time zone,
    CONSTRAINT uk_guests_event_device UNIQUE (event_id, device_token),
    CONSTRAINT fklh0yk4obxangboybk2b6u49b9 FOREIGN KEY (event_id) REFERENCES events (id)
);

CREATE TABLE photos (
    id uuid PRIMARY KEY,
    created_at timestamp(6) with time zone NOT NULL,
    deleted boolean NOT NULL,
    storage_id varchar(255) NOT NULL,
    url varchar(2048) NOT NULL,
    event_id uuid NOT NULL,
    guest_id uuid NOT NULL,
    CONSTRAINT fknpvw5yr57x3pd0itvde31whox FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT fkoavbq2euq47j8m5vj9dn5x9e1 FOREIGN KEY (guest_id) REFERENCES guests (id)
);

CREATE INDEX idx_users_role ON users (role);
CREATE INDEX idx_events_owner ON events (owner_id);
CREATE INDEX idx_events_status ON events (status);
CREATE INDEX idx_guests_event ON guests (event_id);
CREATE INDEX idx_photos_event_created ON photos (event_id, created_at);
CREATE INDEX idx_photos_guest ON photos (guest_id);
