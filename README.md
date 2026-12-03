# Event photo sharing

The project is a multi-event photo-sharing platform. The first intended event is a wedding on **31 March 2027**. The Hebrew client supports host administration, event management, and guest links.

## Requirements

- Java 21
- Maven 3.9+
- Node.js 20+ and npm
- Docker Desktop (for the included local PostgreSQL service), or a PostgreSQL 16+ instance

## Local setup

1. Copy `.env.example` to `.env` if it does not exist. This checkout already has a generated JWT secret. Before the first server start, fill in `SUPER_ADMIN_EMAIL` and `SUPER_ADMIN_PASSWORD`.
2. From the project root, start PostgreSQL with `docker compose up -d`.
3. From the project root, start the API in PowerShell with `./run-server.ps1`. The script loads `.env` and runs `server/mvnw.cmd`.
4. In a second PowerShell terminal, start the client with `cd client; npm run dev -- --host`. Vite reads `client/.env.local`, which contains only `VITE_API_URL` and `VITE_PUBLIC_APP_URL`. Leave `VITE_API_URL` empty to use the Vite `/api` proxy to `http://localhost:8080`.
5. Open `http://localhost:5173`. The API health endpoint is `http://localhost:8080/api/health`.

### Testing from a phone through a forwarded port

Forward port 5173 in VS Code or Antigravity and set the root `.env` variable `CLIENT_ORIGIN` to the exact HTTPS URL shown for that forwarded port. In `client/.env.local`, leave `VITE_API_URL` and `VITE_PUBLIC_APP_URL` empty. The API uses relative `/api` requests through Vite's proxy, and the guest URL uses the browser's current origin. Vite allows forwarded hosts ending in `.devtunnels.ms`.
## Environment variables

| Variable | Purpose |
| --- | --- |
| `DATABASE_URL` | JDBC URL (defaults to local Compose PostgreSQL) |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | Database credentials |
| `SERVER_PORT` | HTTP port (default `8080`) |
| `SUPER_ADMIN_EMAIL` / `SUPER_ADMIN_PASSWORD` | Initial admin credentials, required before the first admin row exists |
| `JWT_SECRET` | Required signing secret of at least 32 UTF-8 bytes |
| `JWT_EXPIRY_SECONDS` | Access token lifetime in seconds (default `3600`) |
| `CLIENT_ORIGIN` | Allowed browser origin (default `http://localhost:5173`; use the exact forwarded HTTPS URL for phone testing) |
| `VITE_API_URL` | Optional API origin, with no `/api` suffix; leave empty to use the Vite proxy at `/api` |
| `VITE_PUBLIC_APP_URL` | Optional public client origin for guest links; leave empty to use the current browser origin |

From `server/`, run `mvn test` with Docker running to verify authentication and host administration against a temporary PostgreSQL database.

## Server container

Build with `docker build -t event-photo-server ./server`. Run it with the variables above, pointing `DATABASE_URL` at a reachable PostgreSQL database. The image listens on port 8080.

## Render deployment

Build the combined client and API image from the repository root with `docker build -t eventshare:local .`. See [DEPLOY.md](DEPLOY.md) for the Render web service, PostgreSQL connection, and production settings.
