# RelayCore
### Reliable Webhook Delivery Platform

RelayCore is a webhook delivery platform built with **Java, Spring Boot and PostgreSQL**. It enables applications to register webhook receivers, ingest events through REST APIs, and deliver events asynchronously with reliable retry handling, request signing and delivery tracking.

**Live Demo:** https://relaycore-frontend.onrender.com  
**Source Code:** https://github.com/swapnika19/relaycore

---

## Overview

Webhook delivery is a critical part of communication between distributed systems. Network failures, unavailable receivers and duplicate requests can make reliable event delivery challenging.

RelayCore addresses these challenges through an asynchronous delivery architecture with persistent event storage, controlled retries, idempotency and delivery observability.

## Key Features

- **Receiver Management:** Register and manage webhook endpoints.
- **Event Ingestion:** Accept events through REST APIs.
- **Idempotency:** Prevent duplicate event processing using idempotency keys.
- **Asynchronous Delivery:** Process webhook deliveries independently of incoming API requests.
- **HMAC-SHA256 Signing:** Sign outgoing webhook requests for authenticity verification.
- **Retry Mechanism:** Retry unsuccessful deliveries with backoff.
- **Dead-Letter Handling:** Track deliveries that exhaust their retry attempts.
- **Manual Replay:** Re-trigger failed or dead-lettered deliveries.
- **Delivery Tracking:** Maintain delivery history, attempt counts and execution details.
- **Concurrent Workers:** Use PostgreSQL row locking with `FOR UPDATE SKIP LOCKED` for concurrent delivery processing.
- **SSRF Protection:** Validate receiver destinations and apply protections against unsafe URLs and DNS rebinding.

## Architecture

```text
                 Client Application
                         |
                         v
                  REST API Layer
                         |
             +-----------+-----------+
             |                       |
             v                       v
       Receiver Manager        Event Ingestion
                                     |
                                     v
                              Idempotency Check
                                     |
                                     v
                                PostgreSQL
                                     |
                                     v
                            Delivery Workers
                                     |
                          +----------+----------+
                          |                     |
                          v                     v
                    HMAC Signing          Retry Handling
                          |                     |
                          v                     v
                   Receiver Endpoint      Dead-Letter Queue
                          |
                          v
                  Delivery Status
                          |
                          v
                   Delivery History
```

## Technology Stack

| Component | Technology |
|---|---|
| Backend | Java 21, Spring Boot |
| Frontend | React, TypeScript, Vite |
| Styling | Tailwind CSS |
| Database | PostgreSQL |
| Database Migrations | Flyway |
| Build Tool | Maven |
| HTTP Communication | REST APIs, Java HTTP Client |
| Deployment | Docker, Render |
| Version Control | Git, GitHub |

## API Overview

All protected API endpoints require an `X-API-Key` header.

| Method | Endpoint | Description |
|---|---|---|
| GET | `/health` | Application health check |
| GET | `/receivers` | Retrieve registered receivers |
| POST | `/receivers` | Register a receiver |
| POST | `/events` | Ingest an event |
| GET | `/deliveries` | Retrieve delivery records |
| GET | `/deliveries/{id}/details` | Retrieve delivery details |
| POST | `/deliveries/{id}/replay` | Replay a delivery |

## Reliability and Security

RelayCore incorporates several mechanisms for reliable event processing:

- Database-backed event and delivery persistence.
- Idempotency checks during event ingestion.
- Concurrent worker processing using PostgreSQL row-level locking.
- Retry handling for unsuccessful HTTP deliveries.
- Dead-letter handling for exhausted deliveries.
- HMAC-SHA256 signatures for outgoing requests.
- Receiver URL validation to reduce SSRF risks.
- DNS resolution validation to mitigate DNS rebinding attacks.
- API key-based request authentication.

## Local Development

### Prerequisites

- Java 21
- Maven
- PostgreSQL
- Node.js 22 or later
- npm

### 1. Clone the repository

```bash
git clone https://github.com/swapnika19/relaycore.git
cd relaycore
```

### 2. Configure PostgreSQL

Create a database named `relaycore`.

Configure the backend environment variables:

```text
DB_PASSWORD=your_database_password
API_KEY=your_api_key
ALLOW_PRIVATE_URLS=true
```

Set the database connection in `application.properties`:

```properties
spring.datasource.url=jdbc:postgresql://localhost:5432/relaycore
spring.datasource.username=postgres
spring.datasource.password=${DB_PASSWORD}
```

Flyway manages database migrations during application startup.

### 3. Start the backend

From the repository root:

```bash
mvn spring-boot:run
```

The backend runs on:

```text
http://localhost:8080
```

### 4. Start the frontend

Open another terminal:

```bash
cd frontend
npm install
npm run dev
```

Open the local frontend URL printed by Vite.

## Project Structure

```text
relaycore/
├── frontend/
│   ├── src/
│   ├── Dockerfile
│   ├── nginx.conf.template
│   └── package.json
│
├── src/
│   └── main/
│       ├── java/
│       └── resources/
│
├── Dockerfile
├── pom.xml
├── fake_receiver.py
└── README.md
```

## Deployment

RelayCore uses a containerized deployment architecture:

- React frontend served through Nginx.
- Spring Boot backend exposing REST APIs.
- PostgreSQL for persistent event and delivery storage.
- Environment-based configuration for database credentials and API authentication.

The application is deployed on Render.

---

**RelayCore — Reliable event delivery for distributed applications.**
