# Project state — Phase 7C host experience checkpoint (4 December 2026)

## Current production checkpoint

- Production runs as a Docker web service on Render (free plan for now), with Neon PostgreSQL 18 in `eu-central-1`, Cloudinary photo storage, and Gmail SMTP for album email.
- The production domain is `https://eventgallery.co.il`; `www.eventgallery.co.il` redirects to it. DNS is managed in Cloudflare with `@` and `www` CNAME records targeting `eventshare-rmw3.onrender.com`, set to DNS only (not proxied). The domain is registered through `internic.co.il`.
- Render's `CLIENT_ORIGIN` and `PUBLIC_APP_URL` are both set to `https://eventgallery.co.il`.
- The Render free plan blocks SMTP ports and spins the service down after 15 minutes idle. Upgrade to a paid Render instance before the test event in early March 2027 and the wedding on 31 March 2027.
- Render proxy trust is verified through `TRUSTED_PROXY_CIDRS`: the `::1` sidecar, then a `10.x` Render hop, then Cloudflare. `resolvedClientIp` returns the real client IP. The temporary `GET /api/admin/debug/client-ip` diagnostic has been removed.
- Local development uses Docker PostgreSQL only. Production database credentials exist only in Render and are not stored in the repository or local `.env` files.
- Feature freeze is in effect until the wedding on 31 March 2027: make fixes only. Remaining operational preparation includes the test event, pre-wedding preparation, upgrading Render, and raising the guest registration rate limit for shared venue Wi-Fi.

## Exists now

- `server/`: Java 21, Spring Boot, Spring Data JPA, PostgreSQL, repositories, and `GET /api/health`.
- Startup bootstrap creates one `SUPER_ADMIN` from environment variables only when none exists; the stored password is BCrypt-hashed.
- `PhotoStorageService` with configurable stub and Cloudinary implementations.
- `client/`: React, Vite, and TypeScript client with Hebrew host, admin, and public guest screens.
- `compose.yaml` provides local PostgreSQL. The root `Dockerfile` packages React and the API together for production. `server/Dockerfile` still supports a standalone API build.

## Authentication and host administration

| Endpoint | Access | Contract |
| --- | --- | --- |
| `POST /api/auth/login` | Public | Accepts `email` and `password`. Returns `token` and `user` with `id`, `email`, and `role`. |
| `GET /api/auth/me` | Bearer token | Returns the current user's `id`, `email`, and `role`. |
| `POST /api/admin/hosts` | `SUPER_ADMIN` | Accepts `email` and `password`. Returns HTTP 201 with the host's `id`, `email`, `role`, and `enabled`. |
| `GET /api/admin/hosts` | `SUPER_ADMIN` | Lists hosts in email order, including disabled hosts. |
| `PATCH /api/admin/hosts/{id}/enabled` | `SUPER_ADMIN` | Accepts an `enabled` boolean and returns the updated host. A super admin ID returns 404. |
| `GET /api/health`, `/api/public/**` | Public | Health returns `{"status":"OK"}`. The public event lookup is listed below. |

- Spring Security verifies stateless HS256 bearer tokens. `JWT_SECRET` requires at least 32 UTF-8 bytes. `JWT_EXPIRY_SECONDS` defaults to 3600.
- Each protected request reads the account's role, enabled status, and token version from PostgreSQL. Disabling a host increments the version in the same locked update. Re-enabling the host requires a new login. Tokens issued before Phase 6A have no version claim and require a new login.
- Login failures share a single HTTP 401 message. API errors use a JSON `message` field. Host passwords use BCrypt and must be at least eight characters and at most 72 UTF-8 bytes. Duplicate host emails return HTTP 400.
- `CLIENT_ORIGIN` sets the one permitted browser origin and defaults to `http://localhost:5173`.

## Phase 2 verification, 28 November 2026

- The first two full-run attempts on 28 November 2026 could not start the Testcontainers suite because Docker's `npipe:////./pipe/docker_engine` was unavailable. No test methods ran in either attempt.
- The preceding successful full run passed six integration tests on PostgreSQL 17 through Testcontainers. It covered successful login and current user, identical responses for wrong passwords and unknown emails, disabled host login and token rejection, admin permissions, host creation and listing, duplicate emails, public routes, and CORS.
- Added a dedicated test for a super admin attempting to disable their own account, and split it from the host validation test for clearer reporting. The latest run passed all seven tests with no failures, errors, or skips.
- The packaged JAR started against the existing Compose PostgreSQL database. Public health returned HTTP 200 and `{"status":"OK"}`. The existing Phase 1 admin could log in, and `/api/auth/me` returned exactly `id`, `email`, and `role`.
- A token configured to expire in 10 seconds returned HTTP 401 after expiry. Separate starts with missing and short `JWT_SECRET` values both failed with the minimum length error.

## Phase 3A event API

| Endpoint | Behavior |
| --- | --- |
| `POST /api/events` | Creates a draft owned by the caller and returns 201. |
| `GET /api/events` | Lists the caller's events for a host and all events for a super admin, newest first. |
| `GET /api/events/{id}` | Returns an event the caller can manage. |
| `PATCH /api/events/{id}` | Edits the name, event date, upload limit, schedule timestamps, or greeting. |
| `POST /api/events/{id}/open` | Changes draft or closed to open. |
| `POST /api/events/{id}/close` | Changes open to closed. |
| `GET /api/public/events/{slug}` | Public lookup in any status. Returns exactly `name`, `eventDate`, `status`, `uploadLimitPerGuest`, `greeting`, and `coverUrl`. |

- Management routes require authentication. A host receives 404 for another owner's event. A super admin can manage any event. Management responses include `publicSlug`.
- Invalid transitions and unsupported input fields return 400. The API accepts integer upload limits from 1 to 50, with a default of 15 on creation.
- PATCH preserves omitted fields. Explicit `null` clears either schedule timestamp. Dates use ISO date strings and schedule timestamps require an offset. If both timestamps are present, closing must be strictly later at PostgreSQL's microsecond precision. Open and close are manual transitions in this phase.

### Phase 3A verification

- `mvn package` passed on PostgreSQL 17 through Testcontainers. All 14 tests passed, including seven authentication tests and seven event tests. There were no errors or skips.
- The packaged JAR started against Compose PostgreSQL. Unauthenticated `GET /api/health` returned HTTP 200 with `{"status":"OK"}`.

## Phase 3B client

- Hebrew RTL screens: `/login`, `/events`, `/events/new`, `/events/:id`, `/admin/hosts`, and public `/e/:slug`.
- The client stores the JWT in localStorage, checks the current user through `/api/auth/me`, and clears the token on 401. Only super admins see or can open host administration.
- Event schedules send ISO timestamps with the browser's offset for the selected date. Clearing an existing schedule sends `null`. Opening and closing use the existing API actions.
- The event page shows the guest URL, copies it, and downloads its QR code as PNG. The public guest page shows all three statuses and handles unknown slugs.
- Vite reads `VITE_API_URL` and `VITE_PUBLIC_APP_URL` from the root `.env`. See README for running the client and server together.

### Phase 3B verification

- `npm run build` passed, including TypeScript. No standalone lint script is configured. `npm audit` reported zero known vulnerabilities.
- The existing server JAR returned health OK against an isolated PostgreSQL 17.12 instance. Docker Desktop's engine was unavailable, so verification used a temporary local database.
- A Playwright walkthrough in Edge passed at a 390 px viewport. It covered admin login and host creation, listing, disabling and enabling; host login and admin route access; event creation, timestamp offset submission, editing, opening and closing; QR rendering, copying and PNG download; all public event statuses and unknown slugs; event listing and 401 token cleanup. The mobile event details page and QR were also inspected visually.

## Phase 4A guest registration and photos

| Endpoint under `/api/public/events/{slug}` | Contract |
| --- | --- |
| `POST /guests` | Accepts a required name of at most 60 characters and an optional email. Returns HTTP 201 with a fresh, 256-bit URL-safe `guestToken`. |
| `GET /guests/me` | Requires `X-Guest-Token`. Returns `name`, `uploadedCount`, and `remaining`. |
| `POST /photos` | Requires `X-Guest-Token` and exactly one multipart file named `file`. Returns HTTP 201 with `id`, `url`, and `remaining`. |
| `GET /photos` | Public for open and closed events. Returns `items`, `page`, `size`, and `hasNext`. Item fields are `id`, `url`, `guestName`, and `createdAt`. |

- Guest registration and profile lookup work in any event status. Tokens are generated on the server, stored as `deviceToken`, and checked against the event ID. Invalid or missing tokens return 401.
- An upload must target an open event when admitted. A quota or event-state conflict returns 409. Pending uploads reserve both guest quota and event capacity. Deleted photos do not count against the guest quota, but count toward the event cap because their files remain stored.
- JPEG, PNG, and WebP are recognized by their byte signatures. `PHOTO_MAX_FILE_SIZE` defaults to 8 MB, and the multipart request cap adds 64 KB for framing. Unsupported file signatures return 415 and oversized files return 413.
- `PHOTO_STORAGE=stub` returns placeholder URLs. Phase 5A adds temporary storage for ZIP downloads. `PHOTO_STORAGE=cloudinary` requires `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, and `CLOUDINARY_API_SECRET`. Cloudinary uses folders of the form `events/{eventId}`. See [Cloudinary's Java SDK documentation](https://cloudinary.com/documentation/java_image_and_video_upload).
- If finalization fails after storage succeeds, the service clears the reservation and removes the stored asset after confirming no READY row references it. If the database outcome cannot be determined or asset deletion fails, the service logs the storage ID for reconciliation.
- Gallery pagination is zero based, defaults to 20 items, and supports up to 100 per page. It shows only READY, non-deleted photos and sorts by creation time descending, then ID descending. Draft galleries return 409; unknown slugs return 404.

### Phase 4A verification

- `mvn package` passed all 24 tests with PostgreSQL 17 via Testcontainers and stub storage. The 20-request concurrency test recorded 15 successes, 5 quota conflicts, 15 storage calls, and 15 photo rows.
- Integration tests covered actual HTTP multipart size enforcement, asset cleanup after a PostgreSQL write failure, and gallery field filtering.
- The packaged JAR started against a separate PostgreSQL 17 container. Public `GET /api/health` returned HTTP 200 with `{"status":"OK"}`.
- No Cloudinary credentials were configured, so the optional live upload was not run.

## Phase 4B guest client

- `/e/:slug` shows a not-found message for an unknown slug, a waiting message in draft, registration and uploads while open, and the gallery alone after closing.
- Guest tokens are stored in localStorage by slug. The page validates them with `/guests/me` and clears rejected tokens without affecting the host session. Email is optional and the form explains its intended use.
- The client keeps the first selected files that fit the remaining quota, compresses photos to JPEG with a maximum long side of 1920 px and a maximum size of 1 MiB, and runs at most two uploads at once. Each file has its own progress, decode error, and retry. The server remains authoritative for quota and event status.
- The gallery shows guest names and photos in server order, supports pagination and a fullscreen viewer, and refreshes roughly every 20 seconds while open and after a successful upload batch.

### Phase 4B verification

- `npm run build` passed, including the TypeScript build.
- Edge at a 390 px mobile viewport passed guest registration, two simultaneous uploads, browser JPEG conversion, quota enforcement, gallery refresh and pagination, reload with a saved token, invalid token recovery, and the closed gallery. Additional checks passed for retry after a network failure and Hebrew messages for server quota and closed-event rejections.
- All API traffic used the existing server JAR against PostgreSQL 17 with stub storage. The browser supplied test JPEG responses for the stub image URLs to verify rendering and fullscreen viewing.

## Phase 5A event photos and albums

All routes under `/api/events/{id}` require an authenticated event owner or super admin. Other hosts receive 404. Photo actions look up the photo within that event and also return 404 for a photo from another event.

| Endpoint | Contract |
| --- | --- |
| `GET /photos` | Returns `items`, `page`, `size`, and `hasNext`. Items contain `id`, `url`, `guestName`, `createdAt`, and `deleted`, newest first. Defaults to active photos. Pass `includeDeleted=true` to include both active and deleted photos. |
| `DELETE /photos/{photoId}` | Returns 204 after soft deletion. The stored file remains available for restore. |
| `POST /photos/{photoId}/restore` | Returns 204 and restores the photo to the public gallery when the gallery is available. |
| `GET /stats` | Returns `guestCount`, `photoCount` (active photos), `guestsWithEmail`, and `emailsSent` (guests with a sent timestamp). |
| `GET /photos.zip` | Streams all readable active photos as a ZIP attachment using sequential, sanitized UTF-8 file names. |
| `POST /send-album` | Queues album email for a closed event and returns 202 with `queued`. Returns 400 for draft or open events and 503 when email is unconfigured or the queue is full. |

- Moderation takes the event write lock shared by event edits and upload coordination. A restore can put a guest over quota if they already uploaded replacements. The upload API then rejects further uploads.
- ZIP streaming reads metadata in batches and stages one file at a time on disk so a failed storage read can be logged and skipped without leaving a partial ZIP entry. `PHOTO_ZIP_TIMEOUT` defaults to 30 minutes. The stub stores bytes in a temporary directory for the lifetime of the application and keeps returning placeholder public URLs.
- Configure `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, and `PUBLIC_APP_URL` for album email. The sender uses the SMTP username as the From address. The Gmail example uses authenticated STARTTLS on port 587 and expects an App Password. See [Gmail SMTP settings](https://support.google.com/mail/answer/7104828).
- Album email uses a dedicated sender configured directly from the four `SMTP_*` variables. It trims surrounding whitespace, preserves internal password characters, requires authenticated STARTTLS and TLS hostname verification, and uses 5-second connect and 10-second read/write timeouts. Spring Boot's generic `spring.mail.*` settings do not override this sender. Failure logs include the root cause with the SMTP password redacted and protocol debugging disabled.
- A background worker sends a Hebrew plain text email with the event name and `PUBLIC_APP_URL/e/{slug}`. Each guest row is locked while sending, and success records `album_sent_at`. Failed guests keep a null timestamp and can be retried. The in-memory queue does not resume after restart. If SMTP accepts a message but the acknowledgement or database commit is lost, a retry can duplicate that delivery.

### Phase 5A verification

- `mvn package` passed all 33 integration tests on PostgreSQL 17 through Testcontainers, with local stub storage and a mocked mail sender.
- The packaged JAR started against a separate PostgreSQL container. `/api/health` returned OK, an authenticated ZIP contained the photo uploaded through the running server, and a closed event's album request returned 503 with SMTP unset.
- Tests and smoke checks made no Gmail or Cloudinary requests.

## Phase 5B host and guest photo controls

- The host event page shows guest, photo, email address, and sent email counts. The moderation grid pages through photos and supports confirmed deletion, showing deleted photos, and restoring them. Counts refresh after moderation.
- Hosts can download the authenticated photo archive as an event-named ZIP, copy the guest link, share it to WhatsApp in Hebrew, or use native sharing on supported mobile browsers.
- For closed events, hosts can confirm album email with the number of guests who supplied an address. The UI shows how many messages were queued or explains that server email is unconfigured.
- Guests can save an image from the fullscreen viewer. On supported mobile browsers it shares the JPEG, PNG, or WebP file. Otherwise it downloads the blob or offers to open the source in a new tab when the fetch fails.

### Phase 5B verification

- The client production build passed, including TypeScript.
- Edge verified host moderation, statistics, pagination, live guest gallery changes, real ZIP and photo downloads, the WhatsApp URL and text, and the unconfigured SMTP response against the existing server with PostgreSQL and stub storage.
- The browser served test images for the stub URLs. Native Web Share and a successful queued email response were simulated. No live messages were sent.

## Phase 6A server hardening

### Database startup and local reset

- Flyway V1 recreates the four Hibernate tables, including column lengths and nullability, timestamp precision, existing constraints and indexes. Existing defaults for enabled, draft status, upload limit and deleted are Java defaults. V2 adds `users.token_version bigint NOT NULL DEFAULT 0`. Hibernate runs in `validate` mode after migrations.
- For a disposable Hibernate-created Compose database, stop the server, run `docker compose down --volumes` to delete that project's PostgreSQL data volume, then `docker compose up -d` and start the server. Keep a backup if the data matters. Flyway will run V1 and V2 against the empty database. Initial admin credentials are required again after a reset.
- To retain data, first back up the database and verify it matches V1, then explicitly baseline that database at version 1 with Flyway and start the server to run V2. Automatic baselining is off. New production databases start empty and run both migrations.

### Request and event limits

| Limit | Environment settings | Default |
| --- | --- | --- |
| Login per client IP | `LOGIN_IP_RATE_LIMIT`, `LOGIN_RATE_WINDOW` | 10 / 5m |
| Login per normalized email | `LOGIN_EMAIL_RATE_LIMIT`, `LOGIN_RATE_WINDOW` | 10 / 5m |
| Guest registration per client IP across events | `GUEST_REGISTRATION_RATE_LIMIT`, `GUEST_REGISTRATION_RATE_WINDOW` | 60 / 10m |
| Upload per valid guest token | `PHOTO_UPLOAD_RATE_LIMIT`, `PHOTO_UPLOAD_RATE_WINDOW` | 30 / 1m |
| Guests per event | `EVENT_GUEST_CAP` | 1000 |
| Stored photos per event, including soft-deleted photos | `EVENT_PHOTO_CAP` | 3000 |

- Rate limiters use per-key fixed windows and bounded in-memory counters. They reset on restart and return 429 with a JSON `message`. Login counts successful and failed attempts. The guest registration threshold can be raised for a venue where more than 60 guests share an IP and join within ten minutes.
- Event cap conflicts return 409. A PostgreSQL event row lock makes counting and inserting a reservation atomic. The lock is released before writing to storage.
- The app ignores forwarded headers from untrusted TCP peers. When the peer matches a CIDR in `TRUSTED_PROXY_CIDRS`, it walks `X-Forwarded-For` from right to left and uses the first untrusted address. Spoofed entries to its left have no effect. IPv4-mapped IPv6 is normalized to IPv4 for trust and rate limit keys.

### Production profile and privacy

- Set `SPRING_PROFILES_ACTIVE=prod`. Startup requires `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `JWT_SECRET` (at least 32 UTF-8 bytes), and HTTPS origins `CLIENT_ORIGIN` and `PUBLIC_APP_URL`. Cloudinary is the production default and requires its three credentials. Render additionally requires `TRUSTED_PROXY_CIDRS`. Initial admin credentials are conditional on whether a super admin exists. SMTP remains optional. Render supplies `PORT` when `SERVER_PORT` is unset.
- The prod profile suppresses stack traces, internal exception details, and binding errors in fallback HTTP responses. Intentional API messages are preserved. Prod adds `Referrer-Policy: no-referrer` and CSP `frame-ancestors 'none'` alongside Spring Security's `X-Content-Type-Options: nosniff` and `X-Frame-Options: DENY`.
- The existing browser compressor redraws pixels to canvas and encodes a new JPEG. A synthetic GPS-tagged JPEG lost its EXIF in Edge. Direct API uploads can bypass the browser, and Cloudinary can preserve metadata on stored originals. All new Cloudinary uploads specify incoming `fl_force_strip`, which removes EXIF (including GPS), IPTC, and XMP before storing the image, subject to Cloudinary's documented DigitalSourceType exception. Both gallery downloads and ZIP read the stripped stored image. Previously stored assets and local stub bytes are unchanged. See [Cloudinary's metadata stripping reference](https://cloudinary.com/documentation/transformation_reference#fl_force_strip).

### Phase 6A verification

- Maven wrapper `package`: all 41 tests passed with PostgreSQL 17.12 in Testcontainers. Empty databases applied Flyway V1 and V2 and passed Hibernate validation. The suite covers 429 responses, shared venue IPs, spoofed forwarding, concurrent event caps, permanent revocation across re-enable, production startup settings, and sanitized production error responses and headers.
- V1 and the existing Hibernate database produced identical schema-only `pg_dump` output, ignoring the dump's per-run security token.
- A live Cloudinary smoke check uploaded a synthetic GPS-tagged JPEG directly through the packaged storage adapter. The downloaded original decoded successfully and contained no EXIF. Cloudinary confirmed test asset deletion. No existing photos were changed.

## Phase 6A-FIX upload concurrency

- Flyway V3 backfills existing photos as READY. A PENDING row has no storage ID or URL. The database requires both for READY rows and indexes PENDING rows by creation time for cleanup.
- A short READ COMMITTED transaction locks the event, checks OPEN status and both limits, and commits a PENDING photo. Storage then runs outside the transaction. A second transaction changes that row to READY and records the storage ID and URL. An upload admitted before closing can finish after the event closes.
- Storage errors release the reservation. A scheduled job runs every minute and removes reservations older than ten minutes. If storage finishes after cleanup, the server deletes the late asset and returns 409. A crash after the provider creates the asset and before finalization can still leave an orphaned provider asset. Cleanup releases the quota in that case.
- The gallery, host list and moderation, ZIP, and photo statistics use only READY rows. Album email sends a gallery link, so readers see the same READY-only view. Guest quota counts PENDING rows, while the guest's uploaded count is READY only.
- Verification on 2 December 2026: the Maven package build passed all 44 tests with PostgreSQL 17 through Testcontainers. Twenty guests uploading to one event with a 500 ms stub storage delay completed in 797 ms, and storage had no active database transaction. The existing 20-request, 15-slot quota test and the concurrent event cap test passed.
- Additional checks verified quota recovery after storage failure, READY-only reads during an active reservation, stale reservation cleanup, and deletion of an asset that finishes after expiry. A disposable PostgreSQL upgrade test confirmed V3 converted an existing V2 photo to READY and preserved its ID, URL, storage ID, and deletion flag.

## Phase 6B Render deployment

- The root Dockerfile builds the client with empty Vite base URLs and bundles it inside the Spring Boot JAR. The final Java 21 runtime uses a non-root user, activates the prod profile, and listens on Render's `PORT`.
- Spring serves the SPA and same-origin API. Browser GET routes such as `/events/1` and `/e/abc` load the index with `Cache-Control: no-store`. Hashed `/assets/` files are public and immutable for one year. Missing assets and API routes do not fall back to the SPA.
- Production uses the exact canonical HTTPS origin for both `CLIENT_ORIGIN` and `PUBLIC_APP_URL`. Both default to `RENDER_EXTERNAL_URL` on Render and must match when overridden.
- `render.yaml` declares one web service and checks `/api/health`. [DEPLOY.md](DEPLOY.md) covers the manually created database, environment settings, dashboard steps, and proxy trust. Render deployment is a dashboard step for the operator.
- Flyway core and the PostgreSQL module are pinned together at 11.20.0 on Spring Boot 3.4.5. This Flyway release recognizes PostgreSQL 18. The existing V1–V3 SQL files are unchanged. See the [Flyway 11.20.0 PostgreSQL version check](https://github.com/flyway/flyway/blob/flyway-11.20.0/flyway-database/flyway-database-postgresql/src/main/java/org/flywaydb/database/postgresql/PostgreSQLDatabase.java#L42-L48).
- Local verification on 3 December 2026: the Docker build succeeded and the image ran as UID 10001 on the supplied port with a fresh PostgreSQL 17 database. Public health, SPA refreshes, login and token authentication, rejection of foreign origins, asset caching and uncached index responses all passed. Missing API and static paths returned 404. The smoke test used the expected HTTPS Origin header at the container's HTTP boundary, matching the TLS-terminating proxy layout.
- The server regression suite passed all 44 tests with PostgreSQL in Testcontainers.
- Render ingress observations showed a loopback socket peer followed by a Render load balancer and a varying Cloudflare edge. The Blueprint supplies CIDRs for those hops, including Cloudflare's published ranges. For an existing service, replace `TRUSTED_PROXY_REGEX` with the value for `TRUSTED_PROXY_CIDRS` in [DEPLOY.md](DEPLOY.md).
- Render proxy trust was verified from two networks: both observed chains resolved to the same client, spoofed left entries had no effect, untrusted peers ignored forwarding headers, and clients sharing an edge used separate IP rate limit buckets. The temporary client-IP diagnostic endpoint and its endpoint tests have since been removed.
- Verification on 4 December 2026: Maven clean package passed all 47 tests. Flyway applied V1–V3 on local PostgreSQL 18.7 without a version warning. SMTP tests confirmed trimming, STARTTLS settings, and redaction of a simulated 535 error. Diagnostic endpoint tests confirmed SUPER_ADMIN access, HOST 403, and anonymous 401. No live Gmail, Neon, or Render requests were made.
- Current task verification on 4 December 2026: Maven `clean verify` passed all 57 tests with PostgreSQL 17 and 18 through Testcontainers; the client production build passed.

## Phase 7A event cover and greeting

- Flyway V4 adds nullable `greeting`, `cover_storage_id`, and `cover_url` to events. Existing events start without a greeting or cover.
- The event owner or a super admin can set `greeting` through PATCH. The API trims surrounding whitespace, accepts up to 300 characters, and clears the value on empty text or explicit null. Omission preserves the current value. The API returns the stored plain text as-is. Clients must render it as text and never interpret it as HTML.
- `PUT /api/events/{id}/cover` accepts exactly one multipart file named `file` and returns HTTP 200 with `coverUrl`. It shares the guest upload size limit and JPEG, PNG and WebP signature checks. Cover assets use `events/{eventId}/cover`. `DELETE /api/events/{id}/cover` clears the cover and returns 204, including when the cover is already absent. Both routes use the existing ownership rules, including 404 for another host.
- Cover uploads finish storage before taking the event write lock. Replacement and removal commit the new event state before deleting the previous asset. If provider deletion fails, the server logs the asset ID for reconciliation. Covers have no guest photo rows and do not affect guest quotas, event photo caps, galleries, ZIP exports, or photo stats.
- Event management and the public slug lookup expose nullable `greeting` and `coverUrl`. The public response contains no event ID, owner information, email, or storage ID.
- Verification on 4 December 2026: Maven `clean verify` passed all 62 server tests with PostgreSQL 17 and 18 through Testcontainers. Cover lifecycle tests used the local storage stub.

## Phase 7B guest design, QR cards, and branding

- The brand is אלבום אירועים. The client uses an ivory, charcoal, and champagne palette with self-hosted Frank Ruhl Libre and Assistant fonts. The page title, favicon, Open Graph metadata, and album email copy use the new brand.
- The RTL guest page displays the event date, optional cover, and greeting as plain text. A cover that does not load falls back to the bordered cream hero. Registration, upload progress, the remaining photo counter, gallery, and event states use the new design with the existing guest API.
- The authenticated host workspace links to `/events/:id/print` beside the event QR controls. It uses normal event access and the existing guest URL. The print layout places four 105 × 148 mm cards on A4 with cut guides or one card on A4. The guest QR remains black on white.
- Login and host pages share the palette and fonts. Full host design polish remains a later step.
- Verification on 4 December 2026: TypeScript, the client production build, and all 62 server tests passed. Edge at 390 px and 1440 px verified the guest states with fixture data, including the long plain-text greeting, registration, upload, gallery, and viewer. Edge print-to-PDF produced one A4 page in each mode, with the expected card counts, cut guides, and no app controls.

## Phase 7C host experience

- The event page groups details and status, guest customization, QR and printing, photo management, and sharing. Opening, closing, and reopening require confirmation. Each status explains what guests can do.
- Hosts can save or clear a plain-text greeting and see a live 300-character counter. They can preview a selected cover, upload or replace it, remove it after confirmation, and open the public guest view in a new tab.
- The cover uses the guest photo compressor with a 2400 px long-side ceiling and a 1.5 MB JPEG limit. The editor uses the existing authenticated cover and event endpoints.
- Event cards show counts from the event stats endpoint. The empty list links to the creation form, which defaults to 15 photos per guest. Login and host administration use accessible toast feedback and the existing Phase 7B palette and fonts.
- Verification on 4 December 2026: TypeScript and the production build passed. Edge at 390 px and 1440 px exercised the host workflow against a disposable PostgreSQL database and the existing server JAR. The browser saved a compressed JPEG, displayed it and the greeting in the guest tab, replaced and removed the cover, and checked status actions, moderation, event counts, clipboard, WhatsApp link, ZIP, print navigation, and admin host management. Album email was checked with the local mail sender unconfigured.

## Data model

- `users`: UUID primary key; unique email; password hash; `SUPER_ADMIN` or `HOST`; enabled flag; token version; creation timestamp.
- `events`: UUID primary key; required owner foreign key to `users`; name; local event date; `DRAFT`/`OPEN`/`CLOSED`; unique 192-bit random URL-safe public slug; upload limit default 15; nullable opening/closing timestamps, greeting, and cover storage ID and URL; creation timestamp.
- `guests`: UUID primary key; event foreign key; name; nullable email; device token; creation timestamp; nullable album sent timestamp. `(event_id, device_token)` is unique.
- `photos`: UUID primary key; event and guest foreign keys; PENDING or READY status; storage ID and URL required for READY; creation timestamp; soft-delete flag default false.

Indexes cover user role, event owner/status, guest event, and photo event/time and guest. A database check requires a positive upload limit. Flyway manages the schema and JPA validates it.

## Next step

Feature freeze until 31 March 2027: fixes only. Prepare and run the test event, complete pre-wedding preparation, upgrade the Render web service to a paid instance, and raise the guest registration rate limit for shared venue Wi-Fi.

## Verification attempt — 27 November 2026

| Check | Result | Details |
| --- | --- | --- |
| Start PostgreSQL with Compose | Blocked | The installed standalone Compose executable was used because `docker compose` is not registered with this Docker CLI. Compose could not connect to `npipe:////./pipe/dockerDesktopLinuxEngine`. Docker Desktop’s backend API pipe was also missing; elevated WSL status showed the `docker-desktop` distribution stopped. |
| Start server with test admin env | Failed at database connection | Spring Boot and Tomcat initialized, then startup exited because `localhost:5432` refused the PostgreSQL connection. Test credentials were `phase1-test-admin@example.test` and a temporary test-only password. |
| `GET /api/health` | Not verified | The server exited during datasource/JPA startup before the endpoint became available. |
| Super admin row and BCrypt hash | Not verified | No database connection was available, so no row could be created or queried. |
| Restart and duplicate check | Not verified | Requires the unavailable database-backed first startup. |
| `maven-settings.xml` | Not present; not needed by the project | It was a temporary local Maven settings file used during the initial build to place Maven’s dependency cache under the workspace because its default `C:\.m2` location was inaccessible. It was removed after the build and is not required for the project. |

No application code changes were needed during this verification attempt. The database-backed checks can be rerun after Docker Desktop reports its Linux engine as running.

## Completed verification — 27 November 2026

Docker Desktop's engine became reachable. Using the values in `.env.example` and temporary test admin credentials, the following checks passed:

| Check | Result |
| --- | --- |
| PostgreSQL with `compose.yaml` | Passed; `eventshare-postgres-1` started. |
| Server startup against PostgreSQL | Passed. |
| `GET /api/health` | Passed; returned `{"status":"OK"}`. |
| `SUPER_ADMIN` row | Passed; one row for `phase1-test-admin@example.test`. Its password hash had a BCrypt `$2a$` prefix and differed from the test password. |
| Restart without duplicate | Passed; the restarted server returned health `OK` and the `SUPER_ADMIN` count remained one. |

No application code was changed. The earlier blocked attempt remains above as a record of what happened before the Docker engine became available.

## Assumptions

- Event date is a `LocalDate`; opening and closing cutoffs are timezone-aware `OffsetDateTime` values.
- UUIDs are used for entity IDs. The event slug contains 24 random bytes encoded as URL-safe Base64.
- Guest device tokens are generated by the server and are unique within an event.
- A photo belongs to both an event and a guest. The upload service selects the guest by event ID and token before writing the photo.
- The event date is not pre-seeded as a row; 31 March 2027 is recorded as the first intended real use.
