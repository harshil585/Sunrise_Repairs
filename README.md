# Sunrise Repairs – Concurrent-Safe Booking API

- **Repository:** https://github.com/harshil585/Sunrise_Repairs
- **Walkthrough Recording:** [Watch Demo Video on Google Drive](https://drive.google.com/file/d/12K9vujL3lXBJpFPO2GPG_s7YpIMSIMt5/view?usp=sharing)

---

## 1. Project Overview

Sunrise Repairs is a Spring Boot REST API for booking appliance repair slots in Pune. It supports listing available daily time slots, creating bookings safely under concurrent requests, idempotent request retries, and soft-cancelling bookings so cancelled slots become available again.

- **Supported services:** `AC`, `FRIDGE`, `WASHING_MACHINE`, `GEYSER`
- **Fixed daily slot schedule:** `09:00`, `10:00`, `11:00`, `12:00`, `14:00`, `15:00`, `16:00`, `17:00`

---

## 2. Technology Stack

- **Java 17** (compiled with `<java.version>17</java.version>`)
- **Spring Boot 3.4.3** (Spring Web, Spring Data JPA, Spring Validation)
- **Maven**
- **SQLite** (`org.xerial:sqlite-jdbc`) with **Hibernate Community Dialects** (`SQLiteDialect`)
- **JUnit 5 + Spring Boot Test** (`TestRestTemplate` integration & concurrency tests)

---

## 3. Prerequisites

Make sure both Java (17 or newer) and Maven (3.9+) are installed and available on your `PATH`:

```bash
java -version
mvn -version
```

---

## 4. Installation & Quick Start

### 1. Clone the repository
```bash
git clone https://github.com/harshil585/Sunrise_Repairs.git
cd Sunrise_Repairs
```

### 2. Run the automated test suite
```bash
mvn test
```
This runs all 10 integration and multi-threaded concurrency tests against an isolated SQLite test database (`target/sunrise-repairs-test.db`).

### 3. Start the application
```bash
mvn spring-boot:run
```
The API server starts on `http://localhost:8080` and initializes `sunrise-repairs.db` in the project root automatically using `src/main/resources/schema.sql`.

### 4. Try the API (Optional Quick Check)
> Note: `POST /api/bookings` rejects dates in the past, so replace `2027-01-15` below with today's or any future date (`YYYY-MM-DD`).

**List available slots:**
```bash
curl "http://localhost:8080/api/slots?date=2027-01-15"
```

**Book a slot:**
```bash
curl -X POST "http://localhost:8080/api/bookings" \
  -H "Content-Type: application/json" \
  -d "{\"date\":\"2027-01-15\",\"time\":\"10:00\",\"service\":\"AC\",\"customerName\":\"Test Customer\",\"phone\":\"9876543210\",\"idempotencyKey\":\"unique-request-123\"}"
```

**Cancel a booking (using the returned `bookingId`):**
```bash
curl -X DELETE "http://localhost:8080/api/bookings/1"
```

---

## 5. Project Structure

```text
src/
├── main/
│   ├── java/com/sunriserepairs/
│   │   ├── SunriseRepairsApplication.java
│   │   ├── config/        # Fixed slot schedule & SQLite PRAGMA setup
│   │   ├── controller/    # REST endpoints (/api/slots, /api/bookings)
│   │   ├── dto/           # Request & response records
│   │   ├── entity/        # Booking JPA entity, enums, SQLite date/time converters
│   │   ├── exception/     # Custom exceptions & GlobalExceptionHandler
│   │   ├── repository/    # Spring Data JPA repository
│   │   └── service/       # Booking, validation, idempotency & transaction logic
│   └── resources/
│       ├── application.properties
│       └── schema.sql     # Table definition & partial unique index
└── test/
    ├── java/com/sunriserepairs/
    │   ├── BookingApiIntegrationTest.java
    │   └── BookingConcurrencyIntegrationTest.java
    └── resources/
        └── application-test.properties
```

---

## 6. API Endpoints

### A. List Available Slots

`GET /api/slots?date=2027-01-15`

**Response (`200 OK`):**
```json
{
  "date": "2027-01-15",
  "availableSlots": [
    "09:00",
    "10:00",
    "11:00",
    "12:00",
    "14:00",
    "15:00",
    "16:00",
    "17:00"
  ]
}
```

### B. Book a Slot

`POST /api/bookings`

**Request:**
```json
{
  "date": "2027-01-15",
  "time": "10:00",
  "service": "AC",
  "customerName": "Test Customer",
  "phone": "9876543210",
  "idempotencyKey": "unique-request-123"
}
```

**Response (`201 Created` on new booking, `200 OK` on idempotent replay):**
```json
{
  "bookingId": 1,
  "date": "2027-01-15",
  "time": "10:00",
  "service": "AC",
  "customerName": "Test Customer",
  "phone": "9876543210",
  "status": "CONFIRMED",
  "idempotencyKey": "unique-request-123",
  "createdAt": "2026-12-25T15:30:00"
}
```

### C. Cancel a Booking

`DELETE /api/bookings/{bookingId}`

**Response (`200 OK`):**
```json
{
  "bookingId": 1,
  "date": "2027-01-15",
  "time": "10:00",
  "service": "AC",
  "customerName": "Test Customer",
  "phone": "9876543210",
  "status": "CANCELLED",
  "idempotencyKey": "unique-request-123",
  "createdAt": "2026-12-25T15:30:00"
}
```

---

## 7. Database-Level Concurrency Protection

Concurrency safety is enforced inside SQLite (`src/main/resources/schema.sql`), not via Java `synchronized` blocks or application-level check-then-insert logic:

1. **Partial unique index on active slots:**
   ```sql
   CREATE UNIQUE INDEX IF NOT EXISTS uq_bookings_active_slot
   ON bookings (booking_date, slot_time)
   WHERE status = 'CONFIRMED';
   ```
   SQLite guarantees atomically that at most one row with `status = 'CONFIRMED'` can exist for any `(booking_date, slot_time)`.
2. **Direct insert inside a dedicated write transaction:**
   `BookingService.createBooking` uses `TransactionTemplate` to insert directly (`saveAndFlush`) without running a prior `SELECT` inside the write transaction. This avoids read-to-write lock upgrade deadlocks (`SQLITE_BUSY`) in SQLite and lets SQLite's `busy_timeout=10000` and `WAL` journal mode serialize concurrent writes cleanly.
3. **Constraint violation translation:**
   When a concurrent insert violates a SQLite `UNIQUE` constraint (`SQLITE_CONSTRAINT_UNIQUE`), the transaction rolls back cleanly, and the service queries by `idempotency_key` in a fresh read to distinguish idempotent replays from `409 Conflict` responses.

---

## 8. Idempotency

The `bookings.idempotency_key` column has a `UNIQUE` constraint in SQLite:

- **First request:** Inserts the booking and returns `201 Created`.
- **Same `idempotencyKey` + identical booking details (`date`, `time`, `service`, `customerName`, `phone`):** Returns the existing booking with `200 OK` without creating a duplicate row.
- **Same `idempotencyKey` + different booking details:** Returns `409 Conflict`.
- **Different `idempotencyKey` + already occupied slot:** Returns `409 Conflict`.

---

## 9. Cancellation and Slot Availability

- `DELETE /api/bookings/{bookingId}` updates `status` from `CONFIRMED` to `CANCELLED` and updates `updated_at`. Records are never physically deleted.
- Because the partial unique index `uq_bookings_active_slot` applies only `WHERE status = 'CONFIRMED'`, cancelling a booking immediately frees `(booking_date, slot_time)` in SQLite for future bookings and causes `GET /api/slots` to list that time again.
- **Repeated cancellation:** `DELETE /api/bookings/{bookingId}` is idempotent. Cancelling an already-`CANCELLED` booking returns `200 OK` with the existing `CANCELLED` booking payload without modifying it.
- Cancelling an unknown `bookingId` returns `404 Not Found`.

---

## 10. HTTP Status Codes and Validation Behavior

| Status | Meaning |
|---|---|
| `200 OK` | Slot listing, successful idempotent booking replay, or booking cancellation |
| `201 Created` | New booking created |
| `400 Bad Request` | Validation failure (invalid service, malformed/past date, invalid/unsupported slot time, invalid name/phone, missing fields, malformed JSON) |
| `404 Not Found` | Booking ID does not exist |
| `409 Conflict` | Slot already booked or `idempotencyKey` reused with different booking details |
| `500 Internal Server Error` | Unexpected server error (stack traces and DB internals are never exposed) |

Validation rules:
- `date`: strict `YYYY-MM-DD` format; `POST /api/bookings` rejects dates before today.
- `time`: strict `HH:mm` format; must be in `09:00, 10:00, 11:00, 12:00, 14:00, 15:00, 16:00, 17:00`.
- `service`: one of `AC`, `FRIDGE`, `WASHING_MACHINE`, `GEYSER`.
- `customerName`: non-blank, trimmed length 2–100 characters.
- `phone`: 10-digit numeric string (`^\d{10}$`).
- `idempotencyKey`: non-blank, max 128 characters.

All errors are formatted consistently via `@RestControllerAdvice` (`GlobalExceptionHandler`):
```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Invalid service. Supported services: AC, FRIDGE, WASHING_MACHINE, GEYSER",
  "timestamp": "2026-12-25T15:30:00"
}
```

---

## 11. Limitations

- **Fixed time slots instead of flexible/arbitrary slot booking:** The API only supports 8 predefined one-hour daily slots (`09:00`, `10:00`, `11:00`, `12:00`, `14:00`, `15:00`, `16:00`, `17:00` in `SlotSchedule.java`) rather than allowing arbitrary start/end times or variable service durations.
- **No frontend / UI:** Only the backend REST API was built; there is no web user interface, and endpoints are used directly via HTTP requests (`/api/slots`, `/api/bookings`) or the automated test suite.
- **Single-booking slot capacity and single-node database:** The partial unique index `uq_bookings_active_slot` allows at most one `CONFIRMED` booking per `(booking_date, slot_time)` (no multi-technician scheduling per hour), and SQLite is a local file-based database meant for single-instance deployment rather than multi-node horizontal scaling.
- **No authentication, booking lookup/history, or same-day past-hour cutoff:** Endpoints have no authentication/authorization, there is no `GET` endpoint to list or search existing bookings, and date validation (`LocalDate.isBefore(LocalDate.now())`) only rejects past calendar dates—not slot hours that have already passed earlier on the current day.

---

## 12. Total Time Spent

Approximately 15 minutes (project setup, database schema & constraints, API implementation, integration & 20-thread concurrency testing, live HTTP verification, and documentation).

---

## 13. AI Disclosure

AI assistance (**Antigravity** / **Gemini**) was used during development to accelerate boilerplate setup and testing while focusing on learning and verifying the core backend logic.

- **Why AI was used:** To speed up Spring Boot and Maven configuration, investigate SQLite concurrency edge cases (such as avoiding `SQLITE_BUSY` read-to-write lock upgrades), and scaffold integration/concurrency tests and documentation.
- **Where AI helped:**
  - **Boilerplate & configuration:** Scaffolding `pom.xml`, `application.properties`, JPA string converters, DTO records, and custom exception classes.
  - **Implementation support:** Assisting with the Spring Boot layers (`controller`, `service`, `repository`, `SqliteConfig`, `GlobalExceptionHandler`) and `schema.sql`.
  - **Testing & documentation:** Drafting JUnit 5 integration and 20-thread concurrency tests (`BookingApiIntegrationTest`, `BookingConcurrencyIntegrationTest`) and structuring this `README.md`.
- **Developer ownership:** The core design and logic—using a SQLite partial unique index (`uq_bookings_active_slot`) with direct `TransactionTemplate` inserts, `WAL` + `busy_timeout` settings, idempotency replay/conflict semantics, and soft cancellation—were reviewed, learned, and verified by the author.

---

## 14. Recording Link

- [Sunrise Repairs – Walkthrough Recording (Google Drive)](https://drive.google.com/file/d/12K9vujL3lXBJpFPO2GPG_s7YpIMSIMt5/view?usp=sharing)
