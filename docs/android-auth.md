# Android Authentication

## Local setup

1. Set `DB_JDBC_URL`, `DB_USERNAME`, and `DB_PASSWORD` for a PostgreSQL
   database initialized with the [current schema](../database/packmybag_schema.sql).
   Configure `AUTH_JWT_SIGNING_KEY` as described in the
   [backend README](../backend/README.md). Start the backend with
   `gradlew.bat run` from `backend/`.
2. Run the Android debug build in the Android Emulator. Its default API
   base URL is `http://10.0.2.2:8080`, which reaches the development
   machine. On Android 17 and higher, grant the debug build local network
   access after installing it with
   `adb shell pm grant com.am24.packmybag android.permission.ACCESS_LOCAL_NETWORK`.
   See [Android local network permissions](https://developer.android.com/privacy-and-security/local-network-permission).
3. To use another URL, set `PACKMYBAG_API_BASE_URL` in your Gradle user
   properties or pass `-PPACKMYBAG_API_BASE_URL=https://api.example.com`
   when building. Set an HTTPS URL for release builds. Debug builds allow
   HTTP for the emulator host alias and loopback addresses. To use a USB
   device with a local server, run `adb reverse tcp:8080 tcp:8080` and
   build with `-PPACKMYBAG_API_BASE_URL=http://127.0.0.1:8080`.

## Session behavior

- Registration returns to sign-in after the server creates the account.
  Sign-in and session restoration both check for an active simulation
  before opening authenticated navigation.
- When restoring or refreshing a session, Android removes the previous
  refresh token from persistent storage before sending it. If the process
  stops or the outcome is uncertain, the user signs in again instead of
  resending a potentially consumed token.
- Use **Profile → Exit** to revoke the current session. If logout fails
  and the session is still available, the app shows an error and allows
  another attempt. If a refresh fails on the way to logout, the app can
  clear the local session without receiving confirmation of server
  revocation.

The [API reference](api.md#4-authentication) defines the server contracts.

## Simulation initialization

Android displays a loading indicator during the active simulation lookup.
An active simulation opens the home flow even when its cash balance is zero.
The documented absence response opens the starting balance screen. Lookup
failures show a retry action.

Choose an existing preset or enter a custom USD amount using a decimal
point. A submission disables the amount controls until it finishes. If the
server reports a conflict or the creation outcome is uncertain, Android
checks for an active simulation before allowing another submission.

Simulation requests use the same bearer token and synchronized token
rotation as authentication. The activity-scoped simulation ViewModel keeps
state through configuration changes and clears it when the authentication
session ends. The balance selection screen sits outside the authenticated
back stack.

See [Simulation Initialization](api.md#5-simulation-initialization) for
the endpoint contracts.
