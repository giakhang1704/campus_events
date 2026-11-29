# BKevent

A campus event management system for students at Ho Chi Minh City University of Technology (HCMUT), VNU-HCM. Developed as a team project for the Software Project Management course.

**[Live Application](https://bk-events.vercel.app)** · **[Project Report](https://github.com/Nhien18112/qldapm_report)**

## Key Features

- **Students:** create an account, browse events, register or cancel participation, join waitlists, check in by scanning QR codes, and view attendance records.
- **Organizers:** create and publish events, manage participants, open QR check-in sessions, record attendance manually, and export reports as CSV.
- **Administrators:** search user accounts and create organizer accounts.

When an event reaches capacity, students join a FIFO waitlist and are promoted as places become available. Email notifications are delivered through Brevo.

## Technology and Deployment

| Component | Technology | Platform |
| --- | --- | --- |
| Frontend | Angular | Vercel |
| Backend | Java, Spring Boot, Spring Security, JDBC | Render |
| Database | PostgreSQL, Flyway | Neon |
| Email | Brevo API | Brevo |

The backend follows a layered architecture: Controller → Service → Repository → Database.

## Running the Software Locally

The quickest way to see the app is the [live deployment](https://bk-events.vercel.app). To run the full stack (PostgreSQL + Spring Boot API + Angular UI) on your own machine, use Docker Compose. All commands below run from the **repository root** in PowerShell.

### Prerequisites

| Tool | Needed for |
| --- | --- |
| [Docker Desktop](https://www.docker.com/products/docker-desktop/) (running) | Required: builds and runs the whole stack |
| PowerShell 7 (`pwsh`) | Helper scripts in `scripts/` (Windows PowerShell 5.1 works for setup/seed; test runners need `pwsh`) |
| Python 3.11+ | Optional: scripted attendance demo, catalog import, backups |
| Java 21 + Maven, Node 24 | Optional: running backend/frontend outside Docker |

### 1. Configure and start

```powershell
./scripts/setup-local.ps1            # creates .env with a random DB password and QR key (secrets are not printed)
docker compose up --build -d --wait  # first build takes a few minutes
./scripts/smoke/local.ps1            # PASS = frontend 200, API UP, 15 tables in schema campus
```

| Service | URL |
| --- | --- |
| Web app | http://localhost:4200 |
| API | http://localhost:8080/api (health: `/api/health`) |
| PostgreSQL | `localhost:5432` (credentials in `.env`) |

The database schema is created automatically by Flyway when the backend starts. Ports can be changed in `.env` (`FRONTEND_PORT`, `BACKEND_PORT`, `POSTGRES_PORT`).

### 2. Load demo accounts

```powershell
./scripts/seed-local.ps1                  # adds DEV_SEED_PASSWORD to .env and restarts the backend with seeding on
docker compose logs -f backend            # wait for startup to finish, then Ctrl+C
docker compose up -d --no-deps backend    # restart once more with seeding off (data is kept)
Select-String '^DEV_SEED_PASSWORD=' .env  # shows the shared password of the demo accounts
```

| Email | Role | Notes |
| --- | --- | --- |
| `admin.i1@example.test` | Admin | Account management |
| `organizer.i1@example.test` | Organizer | Owns one seeded DRAFT and one PUBLISHED event |
| `student.i1@example.test` | Student | Active student profile |
| `locked.i1@example.test` | Student | Locked: login is rejected (to demonstrate account locking) |

Seeding never overwrites existing accounts or deletes data. Email delivery is off by default (`MAIL_ENABLED=false`); messages are still written to the outbox table. See [backend/README.md](backend/README.md#cấu-hình-và-chạy-local) to enable Brevo.

### 3. Demonstration walkthrough

Use two browser windows (e.g. one normal, one private) so an organizer and a student can be signed in at the same time.

1. **Admin** (`admin.i1`): open *Quản lý tài khoản* (`/admin/accounts`), search users, create a new organizer account, lock and unlock an account. A newly created organizer must change their temporary password on first login.
2. **Organizer** (`organizer.i1`): in *Sự kiện quản lý* (`/manage`), create an event with a small capacity (e.g. 1) and a registration window that is open now, then publish it.
3. **Student** (`student.i1`, or register a new student from the login page): browse *Khám phá sự kiện* (`/events`), open the event, register. Register a second student to show the **waitlist** (queue position #1); cancel the first registration to show **FIFO promotion**. View *Sự kiện của tôi* (`/my-events`).
4. **Organizer**: open *Người tham gia* (`/participants`) to see registered/waitlisted students and seat counts.
5. **Organizer**: open *Điểm danh* (`/attendance`), start a QR session and display the QR code. **Student**: open *Điểm danh QR* (`/scan`), scan, preview, then confirm the check-in. Manual attendance (with a reason) and attendance history are on the same organizer screen.
6. **Organizer**: open *Báo cáo* (`/reports`) to view statistics and download the CSV.
7. **Health check**: the *Trạng thái hệ thống* page (`/system`, or `http://localhost:8080/api/health`) shows API and database status.

> The browser camera only works on `localhost` or HTTPS. To scan with a phone, use the live deployment, or demonstrate check-in with manual attendance instead.

### Optional: scripted attendance demo (no browser needed)

`scripts/demo-i3.ps1` starts an isolated stack on port 18083 with its own fixtures (your local data is untouched) and drives the QR / manual-attendance / report flow through the API:

```powershell
./scripts/demo-i3.ps1 -Action Start        # build stack, create event + students, open QR session
./scripts/demo-i3.ps1 -Action Preview      # student previews the QR check-in
./scripts/demo-i3.ps1 -Action Confirm      # student confirms check-in
./scripts/demo-i3.ps1 -Action ManualPresent -Student waiting -Reason "Demo"
./scripts/demo-i3.ps1 -Action Report       # attendance statistics
./scripts/demo-i3.ps1 -Action Export       # download CSV
./scripts/demo-i3.ps1 -Action Stop         # remove the demo stack
```

Other actions: `Close`, `Refresh`, `ManualClear`, `History`.

### Running the tests

```powershell
mvn -f backend/pom.xml clean test       # backend unit tests
npm.cmd ci --prefix frontend
npm.cmd ci --prefix scripts/smoke       # Playwright for browser tests (uses installed Microsoft Edge)
./scripts/test-i1.ps1                   # I1 integration: auth, accounts, events
./scripts/test-i2.ps1                   # I2 integration: registration, waitlist, email outbox
./scripts/test-i3.ps1                   # I3 integration: attendance API
./scripts/test-i3-ui.ps1                # I3 browser tests: /attendance and /scan
./scripts/test-i3-reports.ps1           # I3 browser tests: /reports and CSV
```

Each runner uses its own Docker Compose project with a temporary database and separate ports, so it does not touch the local development data.

### Stopping and resetting

```powershell
docker compose down      # stop containers, keep data
docker compose down -v   # stop and DELETE the local database volume (re-run the seed afterwards)
```

### Troubleshooting

| Symptom | Fix |
| --- | --- |
| `Copy .env.example to .env and set password` | Run `./scripts/setup-local.ps1` first |
| `Run scripts/seed-local.ps1 first` | `compose.seed.yaml` was used without seeding; run `./scripts/seed-local.ps1` |
| Port 4200 / 8080 / 5432 already in use | Change `FRONTEND_PORT` / `BACKEND_PORT` / `POSTGRES_PORT` in `.env` |
| Opening a QR session returns `503 QR_KEY_NOT_CONFIGURED` | `ATTENDANCE_TOKEN_KEY` is empty; run `./scripts/setup-local.ps1`, then `docker compose up -d backend` |
| Login returns `429 RATE_LIMITED` | Too many attempts; wait for the `Retry-After` period |
| Scripts blocked by execution policy | `Set-ExecutionPolicy -Scope Process Bypass` in the current terminal |

To run the backend or frontend outside Docker (hot reload), see [backend/README.md](backend/README.md#chạy-local-và-kiểm-thử) and [frontend/README.md](frontend/README.md).

## Documentation

- [Backend and API](backend/README.md)
- [Frontend](frontend/README.md)
- [Deployment and Operations](deploy/OPERATIONS.md)
- [Project Report, Plans, and Diagrams](https://github.com/Nhien18112/qldapm_report)
