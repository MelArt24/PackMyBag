# packmybag-server

This project was created using the [Ktor Project Generator](https://start.ktor.io).

Here are some useful links to get you started:
 * [Ktor Documentation](https://ktor.io/docs/home.html)
 * [Ktor GitHub page](https://github.com/ktorio/ktor)
 * [Ktor Slack chat](https://app.slack.com/client/T09229ZC6/C0A974TJ9). [Request an invite](https://surveys.jetbrains.com/s3/kotlin-slack-sign-up).


## Features
Here's a list of features included in this project:

| Name | Description |
|------|-------------|
| [Call Logging](https://start.ktor.io/p/io.ktor/server-call-logging) | Logs client requests |
| [Call ID](https://start.ktor.io/p/io.ktor/server-callid) | Allows to identify a request/call. |
| [Status Pages](https://start.ktor.io/p/io.ktor/server-status-pages) | Provides exception handling for routes |
| [Authentication](https://start.ktor.io/p/io.ktor/server-auth) | Provides extension point for handling the Authorization header |
| [Authentication JWT](https://start.ktor.io/p/io.ktor/server-auth-jwt) | Handles JSON Web Token (JWT) bearer authentication scheme |
| [Content Negotiation](https://start.ktor.io/p/io.ktor/server-content-negotiation) | Provides automatic content conversion according to Content-Type and Accept headers |
| [kotlinx.serialization](https://start.ktor.io/p/io.ktor/server-kotlinx-serialization) | Handles JSON serialization using kotlinx.serialization library |


## Building & Running

Set `AUTH_JWT_SIGNING_KEY` to a standard Base64 encoding of at least 32
cryptographically random bytes before starting the backend. Use the same key
across instances of the same deployment.

To run the login persistence test, set `LOGIN_TEST_DB_JDBC_URL`,
`LOGIN_TEST_DB_USERNAME`, and `LOGIN_TEST_DB_PASSWORD` for a PostgreSQL test
database with the current schema in `public`. The test writes to temporary
tables scoped to its connection.

The refresh persistence tests use the same test database variables. The test
database role must be able to create schemas. Each test creates and removes
its own schema so it can test rotation across separate connections.
To build or run the project, use one of the following tasks:


| Task | Description |
|------|-------------|
| `./gradlew test`    | Run the tests     |
| `./gradlew build`   | Build the project |
| `./gradlew run`     | Run the server    |

If the server starts successfully, you'll see the following output:
```
2024-12-04 14:32:45.584 [main] INFO  Application - Application started in 0.303 seconds.
2024-12-04 14:32:45.682 [main] INFO  Application - Responding at http://0.0.0.0:8080
```

## Fetch a Tiingo Quote Locally

From the backend directory, run the following in PowerShell. The prompt masks
the token and the task prints the result of `TiingoClient.getQuote("AAPL")`.

```powershell
$tiingoToken = Read-Host "Tiingo API token" -AsSecureString
$env:TIINGO_API_TOKEN = [System.Net.NetworkCredential]::new("", $tiingoToken).Password
try {
    .\gradlew.bat tiingoQuote
} finally {
    Remove-Item Env:TIINGO_API_TOKEN
    $tiingoToken.Dispose()
}
```

The task runs a standalone JVM entry point and requires only the Tiingo
token. It fetches a live quote and counts toward the Tiingo API quota.

## Refresh and Verify a Stored AAPL Quote

Use a PostgreSQL database with the current schema and the
`database/seeds/stocks.sql` seed applied. In your SQL client, find the
NASDAQ listing's UUID.

```sql
SELECT id
FROM assets
WHERE type_code = 'STOCK' AND market_code = 'NASDAQ'
  AND ticker = 'AAPL' AND is_active;
```

From the backend directory, run the following in a dedicated PowerShell
session. Use a JDBC URL with the connection options for your database
and supply the username and password separately.

```powershell
$assetId = Read-Host "AAPL asset UUID"
$env:DB_JDBC_URL = Read-Host "JDBC URL without credentials"
$env:DB_USERNAME = Read-Host "Database username"
$dbPassword = Read-Host "Database password" -AsSecureString
$tiingoToken = Read-Host "Tiingo API token" -AsSecureString
try {
    $env:DB_PASSWORD = [System.Net.NetworkCredential]::new("", $dbPassword).Password
    $env:TIINGO_API_TOKEN = [System.Net.NetworkCredential]::new("", $tiingoToken).Password
    .\gradlew.bat refreshStockQuote "--args=$assetId"
} finally {
    Remove-Item Env:DB_JDBC_URL, Env:DB_USERNAME, Env:DB_PASSWORD, Env:TIINGO_API_TOKEN
    $dbPassword.Dispose()
    $tiingoToken.Dispose()
}
```

The task prints `STORED` or `NOT_NEWER`. Check the stored row in the same
database, replacing the placeholder with the UUID from the first query.

```sql
SELECT asset_id, price_usd, day_change_pct, change_basis, quoted_at, source, updated_at
FROM asset_quotes
WHERE asset_id = '<AAPL asset UUID>'::uuid;
```

## API Documentation

See the [API Reference](../docs/api.md) for endpoint definitions, request and
response contracts, validation rules, and error handling.
