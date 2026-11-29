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

## Documentation

- [Backend and API](backend/README.md)
- [Frontend](frontend/README.md)
- [Deployment and Operations](deploy/OPERATIONS.md)
- [Project Report, Plans, and Diagrams](https://github.com/Nhien18112/qldapm_report)
