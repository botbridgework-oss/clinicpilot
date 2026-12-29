# Clinisutra

Clinic practice management system. (Internal names, such as the `com.clinicpilot` package and the
`CLINICPILOT_*` settings, keep the original project name.)

- `frontend/` - web client
- `backend/` - Java API (`com.clinicpilot`)
- `database/migrations/` - schema migrations
- `docs/` - requirements and documentation

## Deploying

Both parts ship as Docker images (`backend/Dockerfile`, `frontend/Dockerfile`), with a compose file in
`deploy/`. See [docs/aws-deployment.md](docs/aws-deployment.md).

## Running locally

Backend (Java 17; needs a PostgreSQL database and these environment variables):

| Variable | Purpose |
|---|---|
| `CLINICPILOT_DB_URL` | JDBC URL, e.g. `jdbc:postgresql://localhost:5432/clinicpilot` |
| `CLINICPILOT_DB_OWNER_USER` / `CLINICPILOT_DB_OWNER_PASSWORD` | Schema owner; Flyway migrates as this user |
| `CLINICPILOT_DB_USER` / `CLINICPILOT_DB_PASSWORD` | API login user; must be a member of `clinicpilot_app` and must not own the tables |
| `CLINICPILOT_JWT_SECRET` | At least 32 bytes; signs access tokens |
| `SIGNUP_EMAIL_PROVIDER` | Optional: `disabled` (default) or `brevo`, for "Register Your Clinic". `brevo` needs `BREVO_API_KEY` and `SIGNUP_SENDER_EMAIL` (a sender verified in Brevo) |
| `CLINICPILOT_WHATSAPP_PROVIDER` | Optional: `disabled` (default), `mock` or `meta`. See [docs/whatsapp-setup.md](docs/whatsapp-setup.md) |

```
cd backend
./mvnw spring-boot:run                                        # empty database
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo        # plus two synthetic demo clinics
```

### Against Supabase (`local` profile, Windows PowerShell)

The `local` profile connects to a Supabase PostgreSQL database over TLS (`sslmode=require`).
Copy `backend/local-env.example.ps1` to `backend/local-env.ps1` (ignored by git), fill in the
`SUPABASE_DB_*` values and `CLINICPILOT_JWT_SECRET`, then:

```powershell
cd backend
. .\local-env.ps1
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
Invoke-RestMethod http://localhost:8080/actuator/health | ConvertTo-Json -Depth 5
```

- Flyway is off in this profile unless `CLINICPILOT_FLYWAY_ENABLED` is `true`, so starting the
  backend never changes the database. Hibernate only validates the tables against the entities.
- Use the direct connection or the session pooler (port 5432). The transaction pooler (6543)
  does not work: the current clinic is kept in a session variable.
- The health check's `databaseAccess.rowLevelSecurity` says whether row-level security applies
  to the connected user. It does not for `postgres`; set `SUPABASE_DB_APP_USER` /
  `SUPABASE_DB_APP_PASSWORD` to a member of `clinicpilot_app` that owns no tables.

Frontend (Node 22):

```
cd frontend
npm install
npm run dev        # http://localhost:5173, forwards /api to localhost:8080
```

### Demo mode and production

The `demo` profile is the only way to get synthetic clinics, the mock WhatsApp provider and the
unreachable `00000xxxxx` test phone range. Without it the backend refuses to start if the mock
provider or the test range is switched on, and the frontend takes its cue from the server, so a
production build has no demo switch of its own. A demo system shows a banner on every page.

## Tests

```
cd backend  && ./mvnw test     # integration tests start a throwaway PostgreSQL in Docker
cd frontend && npm test
```
