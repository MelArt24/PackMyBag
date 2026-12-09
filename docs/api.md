# PackMyBag - API Reference

This document is the source of truth for HTTP endpoints and client-facing
contracts. Implemented endpoints describe the current backend behavior;
planned endpoints are not available until implemented.

## 1. General Conventions

- Production requests use HTTPS.
- Requests with a JSON body use `Content-Type: application/json`.
- JSON field names use camelCase. All fields in the request examples are
  required strings unless stated otherwise.
- Protected endpoints use `Authorization: Bearer <accessToken>`.
- UUIDs are represented as strings. Token lifetimes are expressed in seconds.
- API versioning and the production base URL remain to be defined.
- Never log passwords or raw tokens.

## 2. Endpoint Reference

| Method | Path | Authentication | Status |
|---|---|---|---|
| POST | [`/auth/register`](#41-register) | None | Implemented |
| POST | [`/auth/login`](#42-login) | Credentials in body | Implemented |
| POST | [`/auth/refresh`](#43-refresh-token) | Refresh token in body | Implemented |
| POST | [`/auth/logout`](#44-logout) | Bearer access token | Implemented |
| GET | [`/simulations/active`](#52-get-active-simulation) | Bearer access token | Implemented |
| POST | [`/simulations`](#53-create-simulation) | Bearer access token | Implemented |
| GET (WebSocket) | [`/market/quotes/stream`](#6-market-quote-stream) | Bearer access token | Implemented |
| GET | [`/assets`](#111-list-assets) | Bearer access token | Implemented |
| GET | [`/assets/{id}`](#112-get-asset) | Bearer access token | Implemented |
| GET | [`/assets/{assetId}/history`](#141-get-asset-price-history) | Bearer access token | Implemented |
| POST | [`/trades`](#12-execute-trade) | Bearer access token | Implemented |
| GET | [`/portfolio`](#131-get-portfolio) | Bearer access token | Implemented |
| GET | [`/portfolio/history`](#142-get-portfolio-history) | Bearer access token | Implemented |
| GET | [`/transactions`](#132-list-transactions) | Bearer access token | Implemented |
| GET | [`/profile`](#151-get-profile) | Bearer access token | Implemented |
| GET | [`/achievements`](#152-list-achievements) | Bearer access token | Implemented |
| POST | [`/progression/events`](#153-submit-a-progression-event) | Bearer access token | Implemented |
| GET | [`/`](#9-development-endpoints) | None | Development |
| GET | [`/json/kotlinx-serialization`](#9-development-endpoints) | None | Development |

## 3. Common Request and Response Models

### TokenResponse

Used by Login and Refresh on success (`200 OK`, JSON).

```json
{
  "accessToken": "<signed-JWT>",
  "refreshToken": "<opaque-refresh-token>",
  "tokenType": "Bearer",
  "expiresIn": 900
}
```

| Field | Type | Description |
|---|---|---|
| `accessToken` | String | Signed JWT for protected requests |
| `refreshToken` | String | Opaque, 43-character Base64URL token without padding |
| `tokenType` | String | Always `Bearer` |
| `expiresIn` | Integer (64-bit) | Access token lifetime in seconds, at most 900 |

On refresh, `expiresIn` can be smaller than 900 near absolute session
expiration. Both Login and Refresh set `Cache-Control: no-store`.

See [System Architecture](architecture.md#41-authentication) for JWT
claims, token lifetimes, security and session management.

### Shared credential validation

- Email is normalized using `trim().lowercase()`, limited to 320 characters
  with a local part of 1–64 characters, and validated against the backend's
  email pattern (ASCII local part and dotted domain).
- Password length is 8–128 Unicode code points. Passwords are not trimmed
  or otherwise normalized.
- JSON deserialization uses kotlinx.serialization; malformed bodies,
  missing required fields or incompatible field types are rejected.

## 4. Authentication

### 4.1 Register

`POST /auth/register`

Creates a user account and its progression record atomically.
No access token, refresh token or investment simulation is created.

Request:

```json
{
  "nickname": "Investor",
  "email": "user@example.com",
  "password": "ExamplePassword123"
}
```

Nickname must contain 2–50 Unicode code points after trimming ordinary
spaces and must not contain U+0000. Email and password follow the shared
credential validation rules.

Success: `201 Created`

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440000"
}
```

| Status | Response body |
|---|---|
| 201 | JSON object containing the user UUID as `id` |
| 400 | `{"error":"Invalid registration JSON"}` |
| 400 | `{"error":"Invalid field","field":"nickname"}` (or `email`, `password`) |
| 409 | `{"error":"Email is already registered"}` |
| 415 | No application-defined JSON body |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

### 4.2 Login

`POST /auth/login`

Validates credentials and creates an independent session and its initial
refresh token in a single database transaction. No access token is required
in the request.

Request:

```json
{
  "email": "user@example.com",
  "password": "ExamplePassword123"
}
```

Email and password follow the shared credential validation rules.
Success: `200 OK` with [TokenResponse](#tokenresponse).
Response header: `Cache-Control: no-store`.

| Status | Response body |
|---|---|
| 200 | TokenResponse |
| 400 | `{"error":"Invalid login JSON"}` |
| 400 | `{"error":"Invalid field","field":"email"}` (or `password`) |
| 401 | `{"error":"Invalid credentials"}` |
| 415 | No application-defined JSON body |
| 429 | No application-defined JSON body; `Retry-After: 60` |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

Unknown email and incorrect password produce the same authentication
failure. See [Rate Limiting](#8-rate-limiting).

### 4.3 Refresh Token

`POST /auth/refresh`

Rotates the refresh token and issues a new access token within the existing
session. No access token or Authorization header is required.

Request:

```json
{
  "refreshToken": "<current-refresh-token>"
}
```

The refresh token must match `[A-Za-z0-9_-]{43}` exactly; whitespace
is not trimmed.

Success: `200 OK` with [TokenResponse](#tokenresponse).
Response header: `Cache-Control: no-store`.

| Status | Response body |
|---|---|
| 200 | Replacement TokenResponse |
| 400 | `{"error":"Invalid refresh JSON"}` |
| 400 | `{"error":"Invalid field","field":"refreshToken"}` |
| 401 | `{"error":"Invalid refresh token"}` |
| 415 | No application-defined JSON body |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

Client behavior:

- Securely replace both stored tokens after successful rotation.
- Serialize refresh requests; do not send the same refresh token concurrently.
- Unknown tokens, expired unused tokens, expired or revoked sessions, and
  consumed-token reuse return the same generic 401 response.
- Reuse of a consumed token revokes its still-active session, even if that
  consumed token has expired.
- On 401, discard the invalid token pair and require login again.
- If a refresh response is lost after rotation commits, retrying the old token
  can revoke the session. Reauthentication may be required.

### 4.4 Logout

`POST /auth/logout`

Send `Authorization: Bearer <accessToken>` with an empty request body.
The signed `sid` claim identifies the session and `sub` identifies its owner.

| Status | Result |
|---|---|
| 204 | Empty body. The session was revoked or was already revoked, expired, or absent. |
| 401 | Missing, expired, or invalid access token, or missing or invalid `sid`. Check `WWW-Authenticate` for the Bearer challenge. |
| 500 | Plain text. See [Error Handling](#7-error-handling). |

Logout revokes only the identified session. Its refresh tokens can no longer
be used after revocation commits. Previously issued access tokens remain
valid until expiration. If refresh commits first, logout also invalidates the
replacement refresh token.

After a 204 response, clear the local token pair and discard any late
refresh response for that session. An older access token without `sid`
can still be used on other protected routes until it expires. Refresh with
a valid refresh token to obtain an access token with `sid` before logout.

## 5. Simulation Initialization

Both endpoints require a valid Bearer access token. The server derives the
owner from the validated JWT `sub` claim, never from a client-supplied user ID.
An active simulation is a row in `simulation_runs` with `ended_at IS NULL`,
regardless of its cash balance.

### 5.1 SimulationResponse

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440001",
  "initialCashUsd": "1000.00",
  "cashBalanceUsd": "1000.00",
  "startedAt": "2026-12-03T08:00:00Z"
}
```

| Field | Type | Description |
|---|---|---|
| `id` | String (UUID) | Simulation identifier |
| `initialCashUsd` | String (decimal) | Original starting balance in USD |
| `cashBalanceUsd` | String (decimal) | Current available cash in USD |
| `startedAt` | String (ISO 8601 UTC) | Creation timestamp |

Money is represented as decimal strings with exactly two fractional digits
in responses. Use exact decimal arithmetic (BigDecimal), not floating point.

### 5.2 Get Active Simulation

`GET /simulations/active`

No request body. Returns only the authenticated user's active simulation.

| Status | Response body |
|---|---|
| 200 | [SimulationResponse](#51-simulationresponse) |
| 404 | `{"error":"Active simulation not found"}` |
| 401 | Bearer challenge for missing or invalid access token |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

An active simulation with zero cash still returns 200. Archived simulations
are not returned. Successful responses and the simulation-not-found
response use `Cache-Control: no-store`.

### 5.3 Create Simulation

`POST /simulations`

Request (`Content-Type: application/json`):

```json
{
  "initialCashUsd": "1000.00"
}
```

The required string must match `[0-9]+(\.[0-9]{1,2})?` in full and represent
a value between 100 and 20000 USD inclusive. Reject whitespace, signs,
exponents, more than two fractional digits, and out-of-range values;
do not round invalid input.

After authentication and validation, create a simulation atomically with
the authenticated user's ID, both cash fields equal to the selected amount,
a server-generated ID and creation timestamp, and NULL end time and final
value. Do not modify any existing simulation, progression, holdings,
transactions or snapshots.

Enforce the one-active-simulation invariant using the existing partial
unique index `ux_sim_one_active_per_user`. Concurrent or repeated valid
creation requests while an active simulation exists must not create a
second run or change its balance. Map only the active-simulation uniqueness
conflict to 409; unexpected database failures remain server errors.
Archived runs alone do not prevent creation.

| Status | Response body |
|---|---|
| 201 | [SimulationResponse](#51-simulationresponse) |
| 400 | `{"error":"Invalid simulation JSON"}` for malformed or missing/wrong-type required fields |
| 400 | `{"error":"Invalid field","field":"initialCashUsd"}` for invalid amount strings |
| 401 | Bearer challenge for missing or invalid access token |
| 409 | `{"error":"Active simulation already exists"}` |
| 415 | No application-defined JSON body |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

Successful creation responses use `Cache-Control: no-store`.

### 5.4 Client Initialization Flow

- After login or successful session restoration, request the active
  simulation. On 200, open the authenticated home flow; on the documented
  404 response, open `ChooseSumToInvestScreen`.
- On 201 from creation, open the home flow using the returned simulation.
- On 409 or an uncertain creation outcome (e.g. lost response), retrieve
  the active simulation again before retrying creation.
- Treat authentication failures through the existing authentication flow.
  Transport failures, unexpected responses and server errors must not
  be interpreted as absence of a simulation.
- Simulation reset is a separate, planned operation; creation never
  archives or replaces an existing active run.

## 6. Market Quote Stream

Connect with a WebSocket `GET /market/quotes/stream` upgrade and send
`Authorization: Bearer <accessToken>` in the HTTP headers. Use `wss://` in
production. Missing, invalid, or expired access tokens receive HTTP
`401 Unauthorized` before upgrade. A successful upgrade returns HTTP
`101 Switching Protocols`. The stream sends JSON text frames and requires
no application messages from the client.

The first message is a `SNAPSHOT` of the latest broadcast state for every
active asset in the startup catalog. Replace local state with the snapshot.
Each subsequent `UPDATE` contains one or more complete quote states. Upsert
each state by `assetId`. An asset absent from an update retains its previous
state. Updates are batched at the configured broadcast interval, which
defaults to one second. Freshness and session changes can produce updates
between price ticks.

```json
{
  "type": "SNAPSHOT",
  "quotes": [
    {
      "assetId": "b69b101c-c53c-459d-89a6-eea3ce97a7de",
      "ticker": "AAPL",
      "priceUsd": null,
      "quotedAt": null,
      "dayChangePct": null,
      "changeBasis": null,
      "source": null,
      "quoteStatus": "UNAVAILABLE",
      "tradingSessionStatus": "OPEN",
      "isTradable": false
    }
  ]
}
```

| Quote field | JSON type | Meaning |
|---|---|---|
| `assetId` | String | Asset UUID |
| `ticker` | String | Catalog ticker |
| `priceUsd` | String or null | Exact plain decimal USD price per unit |
| `quotedAt` | String or null | ISO 8601 UTC quote timestamp |
| `dayChangePct` | String or null | Exact plain decimal percentage change when a comparison is available |
| `changeBasis` | String or null | `PREVIOUS_CLOSE` or `ROLLING_24H` |
| `source` | String or null | Currently `TIINGO` when a quote is available |
| `quoteStatus` | String | `FRESH`, `STALE`, or `UNAVAILABLE` |
| `tradingSessionStatus` | String | `OPEN`, `CLOSED`, or `CALENDAR_UNAVAILABLE` |
| `isTradable` | Boolean | True for a fresh quote during an open supported session |

With `UNAVAILABLE`, all five nullable fields are explicitly null. Stale
quotes retain their last valid values. A quote can have a price and still
lack both comparison fields. Catalog entries outside the supported feed
currently have unavailable quotes and sessions. `isTradable` represents
market-level eligibility. User-specific checks can still reject a trade.

The server sends WebSocket pings every 20 seconds with a 15-second pong
timeout. An access token expiring after upgrade closes the stream with
`1008` (policy violation). Obtain a valid token through the HTTP
authentication endpoints and reconnect. Code `1013` indicates that the
catalog is still loading or the client could not keep up. Reconnect after
a short delay and apply the new snapshot. Server shutdown can close the
stream with `1001`, and an unexpected server failure can close it with
`1011`. Unreachable peers may observe a transport disconnect instead
of a close frame. Every new connection starts with its own snapshot.

### Manual verification with Postman

1. Run the backend with the usual database, JWT, and Tiingo configuration.
   Use `POST /auth/login` to obtain a test account's access token.
2. Open a Postman WebSocket request to
   `ws://localhost:8080/market/quotes/stream`. Add the Bearer access token
   in Headers before connecting. Confirm the first JSON frame is a
   `SNAPSHOT`, with unavailable quote fields represented as null.
3. Open a second WebSocket request with the same token. Confirm it receives
   its own snapshot. During provider activity, observe changed quote states
   in `UPDATE` frames on both connections.
4. Connect without the header and with a deliberately invalid token.
   Confirm both upgrades fail with HTTP 401.
5. Disconnect one client while leaving the other connected. Reconnect the
   first with a valid token and confirm it receives a fresh snapshot.
6. Keep a connection open past the token's `exp` time. Confirm a `1008`
   close and verify that a new upgrade with the expired token fails with
   HTTP 401. Obtain a new token via HTTP and reconnect for a fresh snapshot.

## 7. Error Handling

The current API does not use a universal error envelope.

- Malformed JSON and invalid fields return JSON with an `error` string
  and, for field validation failures, a `field` string.
- Login and refresh credential failures and duplicate email errors return
  JSON with an `error` string. Logout authentication failures return a
  Bearer challenge.
- Simulation absence and active-run conflicts return JSON with
  an `error` string; authentication failures use a Bearer challenge.
- 415 and 429 do not define a JSON error model; clients must handle the
  HTTP status without relying on a body.
- Unhandled failures return `500 Internal Server Error` with the plain-text
  body `500: Internal server error`.

Clients should handle unexpected response bodies and transport failures
without assuming that every error is JSON.

## 8. Rate Limiting

The current Login rate limiter is in-memory, synchronized and instance-local.

| Parameter | Current behavior |
|---|---|
| Endpoint | `POST /auth/login` |
| Limit | 10 requests per connection peer address |
| Window | Fixed, shared 60-second window |
| Address source | Connection peer address (not forwarded client IP) |
| Capacity | Up to 10,000 distinct addresses per window |
| Rejected requests | `429 Too Many Requests`, `Retry-After: 60` |

All Login requests count before content-type or credential validation.
Once address capacity is reached, requests from new addresses are rejected
until the window resets. Clients behind a shared proxy may share a limit.
Limits are not shared between backend instances; distributed rate limiting
and trusted proxy handling are future decisions. Register and Refresh
currently have no dedicated rate limiter.

## 9. Development Endpoints

These unauthenticated Ktor Generator routes are temporary and are not
production health checks.

| Method | Path | Success response (200 OK) |
|---|---|---|
| GET | `/` | Plain text: `Hello, World!` |
| GET | `/json/kotlinx-serialization` | JSON: `{"hello":"world"}` |

## 10. Related Documentation

- [Project Overview](overview.md)
- [System Architecture](architecture.md)
- [Database Design](database.md)
- [Backend setup and tests](../backend/README.md)

## 11. Asset Catalog

Send `Authorization: Bearer <accessToken>` for both endpoints. Neither
request has a body. The catalog returns static metadata for active assets.
Use the [market quote stream](#6-market-quote-stream) for live prices,
percentage changes, freshness, and trading session status. Join by UUID
using the catalog's `id` and the stream's `assetId`.

### AssetResponse

All fields are required JSON strings.

```json
{
  "id": "b69b101c-c53c-459d-89a6-eea3ce97a7de",
  "typeCode": "STOCK",
  "ticker": "AAPL",
  "name": "Apple Inc.",
  "marketCode": "NASDAQ",
  "quoteCurrency": "USD",
  "unit": "share",
  "quantityStep": "0.000000000001"
}
```

`id` is the asset UUID. `typeCode` is the catalog type code. `ticker` and
`name` identify the listing for display. `marketCode` specifies its market.
`quoteCurrency` is the asset's original quote currency and `unit` is the
unit of quantity. `quantityStep` is the fractional quantity increment in
exact plain decimal notation.

### 11.1 List Assets

`GET /assets`

| Optional query parameter | Behavior |
|---|---|
| `type` | Exact code from `asset_types`. The schema seeds `STOCK`, `ETF`, `CURRENCY`, `CRYPTO`, and `METAL`. Unknown and blank codes return 400. |
| `search` | Literal, case-insensitive substring of ticker or name. Leading and trailing whitespace is removed. Blank search is ignored. Values longer than 150 characters after trimming return 400. |

Both filters can be applied together. The response is ordered by ticker,
market code, and UUID. The MVP returns the full matched list.

| Status | Response |
|---|---|
| 200 | JSON array of AssetResponse objects, or `[]` if no active assets match. |
| 400 | JSON `{"error":"Invalid field","field":"type"}` or the same shape with `"field":"search"`. |
| 401 | Missing, invalid, or expired access token. See the Bearer challenge in `WWW-Authenticate`. |
| 500 | Unexpected server failure, using the standard server error response. |

### 11.2 Get Asset

`GET /assets/{id}`

The path parameter `id` is a hyphenated UUID. Uppercase and lowercase hex
digits are accepted.

| Status | Response |
|---|---|
| 200 | AssetResponse for an active asset. |
| 400 | JSON `{"error":"Invalid field","field":"id"}` for an invalid UUID. |
| 401 | Missing, invalid, or expired access token. See the Bearer challenge in `WWW-Authenticate`. |
| 404 | JSON `{"error":"Asset not found"}` for a missing or inactive asset. |
| 500 | Unexpected server failure, using the standard server error response. |

## 12. Execute Trade

Send a Bearer access token and an `application/json` body containing these
five required string fields.

```json
{
  "clientRequestId": "486ec20e-8210-4729-8aa6-2ddb13effa67",
  "simulationId": "152e8132-222a-47ce-af29-a964a52ea791",
  "assetId": "b69b101c-c53c-459d-89a6-eea3ce97a7de",
  "side": "BUY",
  "quantity": "0.125"
}
```

Use hyphenated UUID strings and the case-sensitive side `BUY` or `SELL`.
Quantity uses ASCII digits and an optional decimal point with digits on both
sides. It must be positive and fit `NUMERIC(28,12)` exactly, with up to 16
integer digits and 12 fractional digits after ignoring trailing fractional
zeros. Signs, whitespace, scientific notation, and JSON numeric values are
rejected. A new trade must match the asset's quantity step.

The token supplies the user identity. Extra fields, including a user ID or
an execution price, are rejected. The backend validates ownership and
determines the execution price and financial state.

`201 Created` returns a new persisted transaction. `200 OK` returns the
original persisted transaction for an identical replay. Both responses set
`Cache-Control: no-store` and use the same JSON shape.

```json
{
  "transactionId": "f07e8b64-1178-48ff-ad1a-8b06f6d1fb3d",
  "clientRequestId": "486ec20e-8210-4729-8aa6-2ddb13effa67",
  "simulationId": "152e8132-222a-47ce-af29-a964a52ea791",
  "assetId": "b69b101c-c53c-459d-89a6-eea3ce97a7de",
  "side": "BUY",
  "quantity": "0.125000000000",
  "unitPriceUsd": "200.0000000000",
  "grossAmountUsd": "25.00",
  "feeUsd": "0.00",
  "executedAt": "2026-12-04T15:00:00Z"
}
```

Financial values are plain decimal strings with 12 fractional digits for
`quantity`, 10 for `unitPriceUsd`, and 2 for `grossAmountUsd` and
`feeUsd`. The persisted `executedAt` is a UTC ISO 8601 timestamp.
Idempotency is scoped to `(simulationId, clientRequestId)`. An identical
replay has the same asset, side, and numeric quantity. The replay returns
the original execution even if the simulation has since been archived or
the market has closed.

Request and trading failures covered by the table return JSON with a
human-readable `error` and a stable `code`. For example,
`{"error":"Insufficient cash","code":"INSUFFICIENT_CASH"}`.

| Status | Code | Condition |
|---|---|---|
| 400 | `INVALID_REQUEST` | Wrong content type, malformed JSON, missing or extra fields, invalid UUID, or invalid side. |
| 400 | `INVALID_QUANTITY` | Quantity is not a positive plain decimal string. |
| 400 | `UNSUPPORTED_PRECISION` | Quantity cannot be represented exactly at the supported precision and scale. |
| 400 | `QUANTITY_STEP_MISMATCH` | Quantity is not a multiple of the asset's quantity step. |
| 401 | — | Missing, invalid, or expired access token. Standard Bearer challenge. |
| 404 | `SIMULATION_NOT_FOUND` | Simulation is missing or owned by another user. |
| 404 | `ASSET_NOT_FOUND` | Asset is missing or inactive. |
| 409 | `IDEMPOTENCY_CONFLICT` | The same request ID was used for a different trade in this simulation. |
| 409 | `SIMULATION_INACTIVE` | A new request targets an archived simulation. |
| 422 | `UNSUPPORTED_ASSET` | The asset is ineligible for trading. |
| 422 | `ZERO_GROSS_AMOUNT` | Gross amount rounds to zero. |
| 422 | `NUMERIC_OVERFLOW` | The trade exceeds financial capacity. |
| 422 | `INSUFFICIENT_CASH` | The simulation has insufficient cash for the purchase. |
| 422 | `INSUFFICIENT_HOLDINGS` | The simulation holds less than the requested sell quantity. |
| 422 | `PURCHASE_ALLOWANCE_EXCEEDED` | The purchase exceeds the remaining stock purchase allowance. |
| 422 | `MARKET_CLOSED` | The regular trading session is closed. |
| 503 | `QUOTE_UNAVAILABLE` | An eligible quote is missing or stale. |
| 503 | `CALENDAR_UNAVAILABLE` | The trading calendar is unavailable. |
| 503 | `LIQUIDITY_UNAVAILABLE` | Required stock ADTV is unavailable. |
| 500 | — | Unexpected failure or invalid internal financial data. Standard server error response. |

### Manual verification in Postman

1. Start the backend with PostgreSQL initialized from
   `database/packmybag_schema.sql`, stock reference data from
   `database/seeds/stocks.sql`, a JWT signing key, and a Tiingo API token.
   Run the successful-trade checks during an open regular US session after
   eligible quotes and stock liquidity data have loaded.
2. Set `baseUrl` to the backend URL (for example, `http://localhost:8080`).
   Sign in with `POST {{baseUrl}}/auth/login` and save the returned access token
   as `accessToken`. Use it in the Bearer Token authorization setting.
3. Use `GET {{baseUrl}}/simulations/active` to find your simulation, or create
   one with `POST {{baseUrl}}/simulations`. Use `GET {{baseUrl}}/assets`
   to find a supported active stock and its quantity increment.
4. Send `POST {{baseUrl}}/trades` with a raw JSON body as shown above. Set
   your simulation and asset UUIDs, generate a new UUID for
   `clientRequestId`, and choose a quantity that matches the increment
   and fits the available cash and purchase allowance. Expect `201`,
   `Cache-Control: no-store`, and the execution details.
5. Resend the same request and expect `200` with the same transaction ID,
   values, and timestamp. Change only the side and resend with the same
   request ID to verify `409 IDEMPOTENCY_CONFLICT`.
6. Use a new request ID and `SELL` with a quantity covered by your holdings.
   Expect `201`. Try a quantity of `"1e-3"` for `400 INVALID_QUANTITY`,
   an access token for another user for `404 SIMULATION_NOT_FOUND`, and
   remove authorization to verify `401`.

## 13. Portfolio and Transaction History

Both endpoints use a Bearer access token and have no request body. The
backend selects the active simulation for the user identified by the token.
Archived simulations are outside this contract. The 200 and 404 responses
use `Cache-Control: no-store`.

| Status | Response |
|---|---|
| 200 | The endpoint's JSON response below |
| 401 | Bearer challenge for a missing, invalid, or expired token |
| 404 | `{"error":"Active simulation not found"}` |
| 500 | Standard server error response |

Financial values are plain decimal strings. Quantity uses 12 fractional digits,
unit prices and average cost use 10, and USD amounts and percentages use 2.
IDs are UUID strings and timestamps are UTC ISO 8601 strings. Nullable fields
are present with JSON `null` when their value is unavailable.

### 13.1 Get Portfolio

`GET /portfolio` is implemented and returns the following fields.

| Field | Meaning |
|---|---|
| `simulationId` | Active simulation ID |
| `initialCashUsd`, `cashBalanceUsd` | Starting cash and available cash |
| `holdingsValueUsd`, `totalValueUsd` | Holdings value and cash plus holdings value |
| `totalPnlUsd`, `totalPnlPct` | Profit or loss relative to initial cash |
| `valuationStatus` | `COMPLETE`, `STALE_QUOTES`, or `UNAVAILABLE` |
| `valuedAt` | Shared evaluation time for cached quote states |
| `holdings` | Array of current holdings, ordered by ticker and asset ID ascending |

| Holding field | Meaning |
|---|---|
| `assetId`, `ticker`, `name` | Asset identity and catalog display metadata |
| `quantity`, `averageCostUsd` | Current units and persisted average acquisition cost |
| `costBasisUsd` | Rounded cost of the remaining position |
| `currentPriceUsd`, `marketValueUsd` | Cached unit price and rounded holding value |
| `unrealizedPnlUsd`, `unrealizedPnlPct` | Profit or loss on the remaining position |
| `quotedAt` | Timestamp of the cached price used |
| `quoteStatus` | `FRESH`, `STALE`, or `UNAVAILABLE` |

A fresh or stale cached price can value a holding regardless of session or
asset trading eligibility. For an unavailable price, `currentPriceUsd`,
`marketValueUsd`, both unrealized P&L fields, and `quotedAt` are null.
Cost basis and available valuations for other holdings are preserved.

One unavailable holding makes the portfolio `UNAVAILABLE` and sets
`holdingsValueUsd`, `totalValueUsd`, `totalPnlUsd`, and `totalPnlPct`
to null. Otherwise, any stale holding yields `STALE_QUOTES`, and all fresh
holdings yield `COMPLETE`. Empty portfolios return `COMPLETE`, an empty
holdings array, `"0.00"` holdings value, and total value equal to cash.
Each percentage is null when its denominator is zero. Quote availability
affects valuation fields within the 200 response.

Example 200 response:

```json
{
  "simulationId": "7590a512-1613-48fd-9dee-e1ecc97cc46e",
  "initialCashUsd": "10000.00",
  "cashBalanceUsd": "9800.00",
  "holdingsValueUsd": "210.00",
  "totalValueUsd": "10010.00",
  "totalPnlUsd": "10.00",
  "totalPnlPct": "0.10",
  "valuationStatus": "COMPLETE",
  "valuedAt": "2026-12-04T15:00:01Z",
  "holdings": [
    {
      "assetId": "d4d67712-cb27-4466-9222-6bc5096eaf81",
      "ticker": "AAPL",
      "name": "Apple Inc.",
      "quantity": "1.000000000000",
      "averageCostUsd": "200.0000000000",
      "costBasisUsd": "200.00",
      "currentPriceUsd": "210.0000000000",
      "marketValueUsd": "210.00",
      "unrealizedPnlUsd": "10.00",
      "unrealizedPnlPct": "5.00",
      "quotedAt": "2026-12-04T15:00:00Z",
      "quoteStatus": "FRESH"
    }
  ]
}
```

#### Verify in Postman

1. Sign in with [Login](#42-login) and save the access token.
2. Send `GET {{baseUrl}}/portfolio` with Bearer Token authorization. Use an
   empty request body and no query parameters.
3. For an account without an active simulation, check 404, the documented
   error body, and `Cache-Control: no-store`. Create a simulation with
   [Create Simulation](#53-create-simulation), then repeat the request.
4. Check 200 and `Cache-Control: no-store`. A new simulation has empty
   holdings. For an account with holdings, check the quote and valuation
   statuses, including explicit nulls for unavailable values.
5. Repeat with authorization disabled and check the 401 Bearer challenge.

### 13.2 List Transactions

`GET /transactions` is implemented.

`GET /transactions?limit=20&offset=0` returns an object with `simulationId`,
integer `limit` and `offset`, and a `transactions` array. Each item contains
the immutable execution fields from [Execute Trade](#12-execute-trade)
(`transactionId`, `clientRequestId`, `simulationId`, `assetId`, `side`,
`quantity`, `unitPriceUsd`, `grossAmountUsd`, `feeUsd`, `executedAt`) and
the associated catalog `ticker` and `name`. Metadata is current catalog
data. Trades remain visible after an asset becomes inactive or a position is
fully sold.

The default limit is 20 and the accepted range is 1–100. The default
offset is 0 and the accepted range is 0–2147483647. Query values must be
single unsigned decimal integers within their ranges. Invalid pagination
returns 400 with `{"error":"Invalid pagination","code":"INVALID_PAGINATION"}`.
Rows are ordered by `executed_at DESC, id DESC` before applying the offset
and limit. An offset past the end returns an empty array. Each response
reflects one database snapshot. New trades can shift later pages between
requests, and large offsets can be slower because PostgreSQL skips rows
before returning the page.

```json
{
  "simulationId": "11111111-1111-4111-8111-111111111111",
  "limit": 20,
  "offset": 0,
  "transactions": [
    {
      "transactionId": "22222222-2222-4222-8222-222222222222",
      "clientRequestId": "33333333-3333-4333-8333-333333333333",
      "simulationId": "11111111-1111-4111-8111-111111111111",
      "assetId": "44444444-4444-4444-8444-444444444444",
      "ticker": "AAPL",
      "name": "Apple Inc.",
      "side": "SELL",
      "quantity": "0.125000000000",
      "unitPriceUsd": "200.0000000000",
      "grossAmountUsd": "25.00",
      "feeUsd": "0.00",
      "executedAt": "2026-12-04T15:00:00.123456Z"
    }
  ]
}
```

#### Postman verification

1. Sign in via `POST /auth/login`, set the returned access token as the
   Bearer token, and send `GET {{baseUrl}}/transactions`. With an active
   simulation, expect 200, `Cache-Control: no-store`, and pagination `20/0`.
2. Send `?limit=1&offset=0` and `?limit=1&offset=1` to inspect consecutive
   entries. Use an offset beyond the history to check for an empty array.
3. Send `?limit=1&limit=2` and expect 400 with `INVALID_PAGINATION`.
   Remove the token and expect 401. Use a token from an account without
   an active simulation and expect 404 with `Cache-Control: no-store`.

#### PostgreSQL verification

Use a disposable PostgreSQL database initialized with the project schema.
Prepare two users with active simulations and a third without one. For
the first user, seed a matching BUY and full SELL without a holdings row,
set the asset inactive in the catalog, and give both trades the same
`executed_at` but different transaction IDs. Give the second user's active
simulation and the first user's archived simulation one trade each.
Compare the first user's API response against this reference query in
psql, after setting `user_id` to the first user's UUID.

```sql
SELECT t.*, a.ticker, a.name
FROM simulation_runs s
JOIN transactions t ON t.simulation_id = s.id
JOIN assets a ON a.id = t.asset_id
WHERE s.user_id = :'user_id'::uuid AND s.ended_at IS NULL
ORDER BY t.executed_at DESC, t.id DESC;
```

Confirm both trades for the inactive asset appear in descending UUID
order, with their stored amounts and no entries from other simulations.
Check that `limit=1` with offsets 0, 1, and 2 returns the first trade,
the second trade, and an empty array respectively. Sign in as the second
user and verify that only their trade appears. Check 404 for the third
user, then create an empty active simulation and check for 200 with an
empty array.

## 14. Historical Data

Both routes require a Bearer access token and have no request body. The
`period` query parameter is required, case-sensitive, and accepted once.
Successful responses are JSON and use `Cache-Control: no-store`.
IDs are UUID strings. Timestamps use UTC ISO 8601 with a trailing `Z`
and optional fractional seconds, such as `2026-12-04T14:30:00Z`.
Dates use the ISO 8601 calendar date format `YYYY-MM-DD`.
Financial values are plain decimal strings without exponent notation.

### 14.1 Get Asset Price History

`GET /assets/{assetId}/history?period=1D`

The asset must be an active USD asset of type `STOCK` on NASDAQ or NYSE.

| Period | Tiingo API | `interval` | Server cache TTL |
|---|---|---|---|
| `1D` | Intraday | `5min` | 5 minutes |
| `1W` | Intraday | `60min` | 60 minutes |
| `1M` | EOD | `daily` | 24 hours |
| `1Y` | EOD | `daily` | 24 hours |

Use the exchange calendar in `America/New_York`. The opening boundary is
inclusive and the closing boundary is exclusive for intraday observations
(09:30 to 16:00 Eastern, or 13:00 on scheduled shortened sessions).
Weekends and exchange holidays have no observations.

- `1D` selects today's session once it opens, including after it closes.
  Before open and on nontrading days, it selects the most recent completed
  session. The selected session changes at its opening instant.
- `1W` includes today and the six preceding Eastern calendar dates.
- `1M` and `1Y` start just after the date one calendar month or year
  before today, respectively. Calendar subtraction clamps the day to the
  last day of the target month when needed. The inclusive end is the most
  recent session whose scheduled close has passed, including today once it
  closes. Only observations already available from the provider are included.

All periods use Tiingo's `close` field. Raw Close does not adjust for
dividends or stock splits. Intraday observations preserve the provider
instant without assigning bucket-start or bucket-end semantics. EOD
observations use the provider's date label as the exchange session date.
The midnight component of an EOD record carries no execution-time meaning.

| Response field | Wire representation |
|---|---|
| `assetId`, `ticker` | UUID string and catalog ticker string |
| `period`, `interval` | Strings from the period table |
| `priceBasis`, `source` | `"RAW_CLOSE"`, `"TIINGO"` |
| `fetchedAt` | UTC timestamp of the successful provider fetch, retained on cache hits |
| `points` | Chronological array of intraday or daily objects |

Each intraday point has exactly `timestamp` and `priceUsd`, for example
`{"timestamp":"2026-12-04T14:30:00Z","priceUsd":"275.1200000000"}`.
Each daily point has exactly `sessionDate` and `priceUsd`, for example
`{"sessionDate":"2026-12-04","priceUsd":"278.4500000000"}`.
Prices have 10 fractional digits. Invalid observations, observations outside the
window or session, and future observations are excluded. Identical observations
collapse into one. A coordinate with differing valid raw prices is omitted.
Missing bars and dates are left as gaps.

```json
{
  "assetId": "607b2939-a462-4ec6-80b1-77917fcc9ecb",
  "ticker": "AAPL",
  "period": "1D",
  "interval": "5min",
  "priceBasis": "RAW_CLOSE",
  "source": "TIINGO",
  "fetchedAt": "2026-12-04T15:00:00Z",
  "points": [{"timestamp":"2026-12-04T14:30:00Z","priceUsd":"275.1200000000"}]
}
```

```json
{
  "assetId": "607b2939-a462-4ec6-80b1-77917fcc9ecb",
  "ticker": "AAPL",
  "period": "1M",
  "interval": "daily",
  "priceBasis": "RAW_CLOSE",
  "source": "TIINGO",
  "fetchedAt": "2026-12-05T13:15:00Z",
  "points": [{"sessionDate":"2026-12-04","priceUsd":"278.4500000000"}]
}
```

| Status | Code | Meaning |
|---|---|---|
| 200 | | Available history. `points: []` is valid when there are no usable observations. |
| 400 | `INVALID_ASSET_ID` | The path value is not a UUID. |
| 400 | `INVALID_PERIOD` | The period is missing, repeated, or unsupported. |
| 401 | | Bearer challenge for missing, invalid, or expired credentials. |
| 404 | `ASSET_NOT_FOUND` | The asset is unknown or inactive. |
| 422 | `UNSUPPORTED_ASSET` | The active asset is outside supported markets, types, or currencies. |
| 503 | `CALENDAR_UNAVAILABLE` | The requested window cannot be resolved using the supported calendar. |
| 503 | `HISTORY_PROVIDER_UNAVAILABLE` | Tiingo is unavailable, returned an unexpected status or response, or is unconfigured. |
| 503 | `HISTORY_RATE_LIMITED` | Tiingo returned 429. Include `Retry-After` in whole seconds when known. |
| 503 | `HISTORY_TIMEOUT` | The interactive deadline expired or the window changed while the request was in flight. |
| 503 | `HISTORY_BUSY` | The service has reached its concurrent cache-load capacity. |
| 500 | | Standard server error response. |

Named errors return `{"code":"CALENDAR_UNAVAILABLE","error":"Trading calendar unavailable"}`
with the applicable code and a human-readable error message. Shared quota
waiting counts toward the interactive deadline. Upstream failures and
expired cached data cannot produce a successful empty response.

### 14.2 Get Portfolio History

`GET /portfolio/history?period=1M`

The backend selects the authenticated user's active simulation. Periods are
`1W`, `1M`, `1Y`, and `ALL`. Evaluate dates in `Europe/Kyiv` using
the same instant as the live valuation. For `1W`, include today and the
previous six calendar dates. For `1M` and `1Y`, include dates after the
date one calendar month or year before today through today, inclusive.
`ALL` starts on the simulation's local start date. Never include dates
before the active simulation started.

| Response field | Wire representation |
|---|---|
| `simulationId` | Active simulation UUID string |
| `period` | Requested period string |
| `points` | Chronological array of `INITIAL`, `HISTORICAL`, and `LIVE` objects |

| `type` | Temporal field | Value and status |
|---|---|---|
| `INITIAL` | `timestamp`, simulation start instant | Starting balance, `COMPLETE`. Include once when the start is in range. |
| `HISTORICAL` | `snapshotDate`, stored Kyiv calendar date | Stored daily total and valuation status. Include only actual stored snapshots. |
| `LIVE` | `timestamp`, current valuation instant | Current portfolio total and valuation status, evaluated once for the response. |

Every point has `type`, `totalValueUsd` (two fractional digits or JSON null),
and `valuationStatus` (`COMPLETE`, `STALE_QUOTES`, or `UNAVAILABLE`),
plus its one temporal field. An unavailable valuation carries JSON null
and creates a chart gap. Dates with missing snapshots contribute no point.
Within the same local date, order the initial point first, the historical
point second, and the live point last. Keep distinct observations on the
same date. Initial and live observations are constructed for the response.

```json
{
  "simulationId": "7590a512-1613-48fd-9dee-e1ecc97cc46e",
  "period": "1M",
  "points": [
    {"type":"INITIAL","timestamp":"2026-12-01T09:00:00Z","totalValueUsd":"10000.00","valuationStatus":"COMPLETE"},
    {"type":"HISTORICAL","snapshotDate":"2026-12-05","totalValueUsd":"10010.00","valuationStatus":"STALE_QUOTES"},
    {"type":"LIVE","timestamp":"2026-12-08T13:15:00Z","totalValueUsd":null,"valuationStatus":"UNAVAILABLE"}
  ]
}
```

Return 200 for available history, including when no daily snapshots exist.
Return 400 with `INVALID_PERIOD` using the error envelope above for a
missing, repeated, or unsupported period. Return the Bearer challenge on
401, `{"error":"Active simulation not found"}` on 404, and the standard
server error on 500. Use `Cache-Control: no-store` for 200 and 404.

#### Postman verification

1. Start the backend with the test PostgreSQL configuration and a Tiingo
   token. Log in and select **Bearer Token** in Postman, using the returned
   access token. Set `baseUrl` to the backend URL.
2. Get a supported stock UUID from `GET {{baseUrl}}/assets`. Send
   `GET {{baseUrl}}/assets/{{assetId}}/history?period=1D` and repeat with
   `1W`, `1M`, and `1Y` using a date within calendar coverage. Verify
   `Cache-Control: no-store`, chronological prices with ten decimal places,
   and the temporal field appropriate to each interval. Repeat within the
   cache TTL and period window to check that `fetchedAt` is reused.
3. Send `GET {{baseUrl}}/portfolio/history?period=1M` before creating a
   simulation and verify the 404 body and `no-store`. Create a simulation
   and repeat for `1W`, `1M`, `1Y`, and `ALL`. A new cash-only simulation
   returns `INITIAL` and `LIVE` with the same value. For a simulation with
   stored snapshots, check dates, values, valuation statuses, and explicit
   nulls against PostgreSQL.
4. Omit the token to verify 401 on both routes. With a token, omit the period,
   send `period=1w`, or send two `period` keys to verify `INVALID_PERIOD`.
   On the asset route also check an invalid UUID and a valid unknown UUID.

#### PostgreSQL verification

Use a disposable PostgreSQL database with two users, an active simulation
for each, and snapshots inside and outside the requested date range. Check
that only the authenticated user's active simulation contributes points.
Compare historical points to `portfolio_snapshots` ordered by
`snapshot_date`, including a missing date and an unavailable valuation.

To verify isolation, pause the backend in a debugger after the active state
query has returned and before the snapshot query. In another connection,
commit a trade or insert an in-range snapshot for that run. Resume the
request. Its live valuation uses the earlier cash and holdings, and its
historical points exclude the newly inserted snapshot. A subsequent history
request sees the committed state. With fixtures that archive the run and
create a replacement in one transaction, repeat the paused read and verify
that each response uses only one simulation ID and its observations. Check
that the reads create no rows in `portfolio_snapshots`.

## 15. Profile and Progression

All three routes require a valid Bearer access token and
derive the account from its authenticated identity. A request cannot act for
another account. Responses use `Cache-Control: no-store`, including errors.
Successful responses are JSON, with camelCase fields, JSON numbers for XP,
levels and counts, booleans for status, string UUIDs, and UTC ISO-8601
timestamps. Timestamps may include fractional seconds.

### 15.1 Get Profile

`GET /profile` refreshes the user's currently verifiable achievements before
returning `200 OK`. It works for accounts without an active simulation.

```json
{
  "userId": "1ecfe9ba-4b67-4759-b86b-30a7af359a71",
  "nickname": "Investor",
  "email": "investor@example.com",
  "createdAt": "2026-12-01T09:00:00Z",
  "totalXp": 20,
  "level": 1,
  "currentLevelMinXp": 0,
  "nextLevelMinXp": 100,
  "xpIntoLevel": 20,
  "xpToNextLevel": 80,
  "xpRequiredForLevel": 100,
  "levelProgress": 0.2,
  "unlockedAchievements": 1,
  "totalAchievements": 14
}
```

`xpIntoLevel` is total XP minus the current level minimum. `xpToNextLevel` is
the next level minimum minus total XP. `xpRequiredForLevel` is the difference
between the two level minimums. `levelProgress` is the fraction
`xpIntoLevel / xpRequiredForLevel` in the half-open interval [0, 1).
Achievement counts use the same visibility rule as the catalog. See the
[level formula](overview.md#5-achievements--progression).

### 15.2 List Achievements

`GET /achievements` refreshes currently verifiable achievements and returns
`200 OK` with the visible catalog sorted by code.

```json
{
  "achievements": [
    {
      "code": "ACCOUNT_OPENED",
      "name": "Account Opened",
      "description": "Create your first simulation.",
      "xpReward": 20,
      "iconKey": "achievement_account_opened",
      "unlockedColor": "#87CFA5",
      "isUnlocked": false,
      "unlockedAt": null
    }
  ]
}
```

Include active achievements and inactive achievements the account previously
unlocked. Inactive locked achievements are omitted. A locked item has an
explicit JSON null in `unlockedAt`. `unlockedColor` is a `#RRGGBB` string or
an explicit null if the catalog omits a color.

### 15.3 Submit a Progression Event

`POST /progression/events` requires `Content-Type: application/json` and
accepts this JSON shape:

```json
{
  "type": "ASSET_HISTORY_VIEWED",
  "assetId": "607b2939-a462-4ec6-80b1-77917fcc9ecb",
  "period": "1Y"
}
```

All fields are required. Validate the UUID, require the exact case-sensitive
type and period above, and reject unknown properties. The asset must be active
and eligible for the equity history endpoint. Android sends the event after
displaying a nonempty one-year chart. The server relies on the client to
report actual viewing and makes no additional Tiingo request.

Return `200 OK` with `newlyUnlockedAchievements` (the achievement objects from
this event's successful inserts) and `progression` (the ten numeric
progression fields from the profile response, without identity fields).
A valid duplicate, including a valid event for another eligible asset after
unlocking LONG_VIEW, returns an empty `newlyUnlockedAchievements` array and
current progression. No idempotency key is required. Validate every
submission against current asset eligibility.

Example first response for an account with no prior XP:

```json
{
  "newlyUnlockedAchievements": [
    {
      "code": "LONG_VIEW",
      "name": "Long View",
      "description": "View a nonempty one-year asset price chart.",
      "xpReward": 20,
      "iconKey": "achievement_long_view",
      "unlockedColor": "#7BBBE2",
      "isUnlocked": true,
      "unlockedAt": "2026-12-01T09:15:00Z"
    }
  ],
  "progression": {
    "totalXp": 20,
    "level": 1,
    "currentLevelMinXp": 0,
    "nextLevelMinXp": 100,
    "xpIntoLevel": 20,
    "xpToNextLevel": 80,
    "xpRequiredForLevel": 100,
    "levelProgress": 0.2,
    "unlockedAchievements": 1,
    "totalAchievements": 14
  }
}
```

### 15.4 Errors

| Status | Behavior |
|---|---|
| 400 | Malformed event JSON, missing or unknown property, wrong field type, invalid UUID, or unsupported event type or period. Return an `error` string and a `field` string for field-specific validation. |
| 401 | Existing Bearer challenge for missing, invalid, or expired authentication. |
| 404 | Missing or inactive event asset. Return `{"error":"Asset not found","code":"ASSET_NOT_FOUND"}`. |
| 415 | Event request content type is unsupported. |
| 422 | Active asset is ineligible for historical prices. Return `{"error":"Unsupported asset","code":"UNSUPPORTED_ASSET"}`. |
| 500 | Unexpected failure uses the standard server error response. |

For example, a request with `"period": "1M"` returns
`{"error":"Unsupported period","field":"period"}`.

### 15.5 Verify in Postman

1. Before testing against Neon, apply the existing achievement catalog seed.
   See the [database seed procedure](database.md#21-users-and-progression).
   Start the backend and set `baseUrl` to its URL in Postman.
2. Register a fresh account and log in. Save the returned access token as
   `accessToken`. Set Bearer Token authentication to `{{accessToken}}` on all
   three requests.
3. Send `GET {{baseUrl}}/profile` and `GET {{baseUrl}}/achievements`. Before
   creating a simulation, expect zero XP, level 1, and 14 locked achievements
   in code order with the standard seed.
4. Select a USD NASDAQ or NYSE stock ID from `GET {{baseUrl}}/assets` and save
   it as `assetId`. Send `POST {{baseUrl}}/progression/events` with raw JSON
   and `Content-Type: application/json`.

   ```json
   {"type":"ASSET_HISTORY_VIEWED","assetId":"{{assetId}}","period":"1Y"}
   ```

5. Expect `200 OK`, one `LONG_VIEW` unlock, and a 20 XP increase. Repeat the
   request and confirm an empty `newlyUnlockedAchievements` array and unchanged
   XP. Check the profile and catalog again for the stored unlock.
6. Change the period to `1M` for `400`, send a nonexistent asset UUID for
   `404 ASSET_NOT_FOUND`, and set the content type to `text/plain` for `415`.
   An active ineligible asset returns `422 UNSUPPORTED_ASSET` if one is available
   in the test database. Remove the Bearer token to verify `401` on each route.
   Check `Cache-Control: no-store` on each response.
