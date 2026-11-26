# PackMyBag - System Architecture

## 1. Overview

PackMyBag is designed as a client-server investment simulation system.

The Android application provides the user interface, while the backend will manage accounts, simulations, trading operations, and persistent data.

All financial operations use virtual funds. No real trades are executed.

**Current status:** The Android application and Ktor backend
are under development. PostgreSQL integration and user
registration are implemented. Login, token refresh,
logout, trading operations, and cloud deployment remain
planned.

## 2. High-Level Architecture

```text
Android Application
        |
        | HTTPS / JSON
        v
   Backend API
        |
        +---- PostgreSQL Database
        |
        +---- External Market Data API
```

The Android client communicates with the backend through an API.

The backend is responsible for enforcing business rules, managing persistent state, and integrating external market data.

## 3. System Components

### 3.1 Android Application

**Technology:** Kotlin, Jetpack Compose, Material 3, Navigation Compose.

Responsibilities:

- Display screens and navigation.
- Collect and validate user input.
- Present portfolio, holdings, market data, and transaction history.
- Send authenticated requests to the backend.
- Handle loading, error, and unavailable-data states.

The Android client must not be the authoritative source for balances, holdings, or completed transactions.

### 3.2 Backend Service

**Status:** Under development.

**Technology:** Kotlin, Ktor, Netty, JVM 21, PostgreSQL
JDBC, HikariCP, kotlinx.serialization.

Responsibilities:

- User authentication and authorization.
- Simulation creation, reset, and archival.
- Buy and sell transaction processing.
- Portfolio and holdings management.
- Market-data retrieval and validation.
- Achievement and progression management.
- Portfolio snapshot generation.

Business rules affecting financial state must be enforced on the server.

### 3.3 PostgreSQL Database

Hosting: Neon (managed PostgreSQL).

PostgreSQL is hosted on Neon and serves as the persistent storage for PackMyBag.

The backend accesses the database through a secure connection. Database credentials must remain on the server and must never be embedded in the Android application.

PostgreSQL will store:

- User accounts.
- Investment simulations.
- Asset information.
- Holdings and transactions.
- Daily portfolio snapshots.
- Achievements and user progression.
- Authentication sessions and refresh token hashes.

Historical simulations and their financial records must be preserved after a reset.

Detailed schema definitions belong in `database.md`.

### 3.4 External Market Data Provider

**Status:** Tiingo selected for stocks; cryptocurrency provider not yet selected.

The backend will integrate with Tiingo to retrieve stock market data, including prices and historical data.

Cryptocurrency market data will be handled through a provider selected separately.

Provider integrations should remain isolated from core trading logic to allow future replacements without changing business rules.

The integration must account for:

- API rate limits.
- Market trading hours.
- Quote freshness.
- Provider failures.
- Differences between stocks and cryptocurrencies.

External market-data failures must not result in transactions being executed using invalid or stale prices.

## 4. Core Data Flows

### 4.1 Authentication

PackMyBag uses email and password authentication with short-lived JWT access tokens and rotating opaque refresh tokens.

| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/auth/register` | Create a user account |
| POST | `/auth/login` | Authenticate and create a session |
| POST | `/auth/refresh` | Rotate tokens |
| POST | `/auth/logout` | Revoke the current session |

**Login API contract**

`POST /auth/login`

Request body:

| Field | Type | Required |
|---|---|---|
| `email` | String | Yes |
| `password` | String | Yes |

Successful response (`200 OK`):

| Field | Type | Description |
|---|---|---|
| `accessToken` | String | Signed JWT access token |
| `refreshToken` | String | Opaque refresh token |
| `tokenType` | String | `Bearer` |
| `expiresIn` | Integer | Access token lifetime in seconds |

Failure responses:

| Status | Reason |
|---|---|
| `400 Bad Request` | Invalid request body or fields |
| `401 Unauthorized` | Invalid credentials |
| `415 Unsupported Media Type` | Unsupported request content type |
| `429 Too Many Requests` | Login rate limit exceeded |
| `500 Internal Server Error` | Unexpected server failure |

Email normalization must match the registration process. Passwords must be verified against the existing Argon2id password hashes without modifying the submitted password.

Successful login creates an authentication session and its initial refresh token in a single database transaction.

**Access tokens**

- Format: signed JWT.
- Lifetime: up to 15 minutes.
- Transmitted using the `Authorization: Bearer` header.
- Contain the user identifier, issuer, audience, issuance time, and expiration.
- Are validated by the backend without persisting individual access tokens.
- JWTs are signed using HS256.
- The signing key must contain at least 256 bits of
  cryptographically secure randomness.
- The signing key is supplied through an environment
  variable and must never be hardcoded.
- The backend must validate the signature, issuer,
  audience, expiration, and required identity claims.
- Missing or invalid signing configuration must prevent
  production startup.

**Refresh tokens**

- Generated using 256 bits of cryptographically secure randomness.
- Stored securely on the Android client.
- Persisted as SHA-256 hashes on the backend.
- Rotated after every successful refresh request.
- Have a sliding lifetime of 30 days.

**Session lifecycle**

1. Successful login creates an independent authentication session and issues a token pair.
2. Refresh requests validate the session and atomically consume the current refresh token before issuing a new token pair.
3. Reuse of a consumed refresh token revokes the associated session.
4. Logout revokes the current session and clears client-side tokens.
5. Password changes revoke all sessions belonging to the user.
6. Expired or revoked sessions require reauthentication.

Sessions have a maximum lifetime of 365 days. Token expiration must not exceed the absolute session expiration.

Multiple concurrent sessions per user are supported. Simulation resets do not affect authentication sessions.

Previously issued access tokens may remain valid until their expiration after session revocation.

The Android client must serialize refresh requests to avoid unintended token reuse. Under strict rotation, a lost refresh response may require reauthentication.

All authentication requests must use HTTPS in production. Passwords, raw tokens, and signing secrets must never be written to logs.

Invalid login credentials must produce a generic authentication failure regardless of whether the email exists.

This section defines the approved authentication design. Implementation status must be tracked separately.

### 4.2 Buy or Sell Operation

1. The user submits a trade request.
2. The backend authenticates the user and identifies the active simulation.
3. The backend validates the asset, quantity, applicable trading limits, and price freshness.
4. The backend verifies the available balance or holdings.
5. The backend atomically records the transaction and updates the simulation's financial state.
6. The result is returned to the Android application.

Duplicate requests must not execute the same intended transaction more than once.

### 4.3 Portfolio Retrieval

1. The Android application requests portfolio information.
2. The backend retrieves the simulation's holdings and balance.
3. The backend determines portfolio values using suitable market prices.
4. The backend returns the portfolio data.

Historical portfolio performance is based on daily end-of-day snapshots.

### 4.4 Simulation Reset

1. The user requests a reset and selects a new starting balance.
2. The backend archives the active simulation.
3. The backend creates a new simulation.
4. User progression remains unchanged.
5. Previous simulations remain accessible in read-only mode.

## 5. Architectural Principles

- **Server authority:** The backend is authoritative for financial state and trading decisions.
- **Data consistency:** Trading and simulation lifecycle operations must preserve database consistency.
- **Idempotency:** Repeated trade requests must not produce duplicate executions.
- **Separation of concerns:** UI, business rules, persistence, and external integrations should remain logically separated.
- **Secure communication:** Client-server communication must use HTTPS.
- **Failure handling:** External service failures must not corrupt simulation state.
- **Historical integrity:** Completed simulations and transaction records must remain preserved.

## 6. Infrastructure

The backend is planned for deployment on Google Cloud.

PostgreSQL is hosted on Neon, independently of the backend infrastructure.

Stock market data is provided by Tiingo. The cryptocurrency market-data provider has not yet been selected.

Monitoring, backup policies, deployment automation, and infrastructure capacity will be defined as development progresses.

## 7. Open Architectural Decisions

- API endpoint structure and versioning.
- Cryptocurrency market-data provider and caching policies for stock and cryptocurrency data.
- Background jobs for portfolio snapshots and market-data updates.
- Neon database backup, recovery, and connection management policies.
- Monitoring, logging, and deployment automation.
- Android application architecture beyond the existing UI structure.

These decisions must be documented when finalized rather than assumed in advance.

## 8. Related Documentation

- [Project Overview](overview.md) — product requirements and business rules.
- [Database Design](database.md) — database schema and persistence rules.

This document describes the intended architecture and should be updated as implementation decisions are finalized.
