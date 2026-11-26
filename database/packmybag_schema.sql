-- PackMyBag — PostgreSQL schema v2
-- Assumptions: base currency USD; all assets can be purchased fractionally;
-- resets archive previous runs; portfolio history is daily;
-- fees are initially zero, but supported for future use.
-- Run on an empty PostgreSQL database (PostgreSQL 13+).
-- All financial changes must be performed by a trusted backend in an ACID
-- transaction; the DDL alone cannot prevent every cross-table inconsistency.

BEGIN;

-- A. Identity and permanent user progress
CREATE TABLE users (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    nickname       VARCHAR(50) NOT NULL,
    email          VARCHAR(320) NOT NULL,
    password_hash  TEXT NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_users_nickname CHECK (length(btrim(nickname)) BETWEEN 2 AND 50),
    CONSTRAINT ck_users_email_not_blank CHECK (length(btrim(email)) > 0)
);

-- Store a normalized email in the backend and enforce case-insensitive uniqueness.
CREATE UNIQUE INDEX ux_users_email_lower ON users (lower(email));

CREATE TABLE auth_sessions (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ NOT NULL,
    revoked_at  TIMESTAMPTZ,

    CONSTRAINT ck_auth_sessions_expiry
        CHECK (expires_at > created_at),

    CONSTRAINT ck_auth_sessions_revoked
        CHECK (revoked_at IS NULL OR revoked_at >= created_at)
);

CREATE INDEX ix_auth_sessions_user
    ON auth_sessions (user_id);

CREATE INDEX ix_auth_sessions_expiry
    ON auth_sessions (expires_at);

CREATE TABLE refresh_tokens (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id  UUID NOT NULL
        REFERENCES auth_sessions(id) ON DELETE CASCADE,
    token_hash  TEXT NOT NULL UNIQUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ NOT NULL,
    used_at     TIMESTAMPTZ,

    CONSTRAINT ck_refresh_tokens_hash
        CHECK (token_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_refresh_tokens_expiry
        CHECK (expires_at > created_at),

    CONSTRAINT ck_refresh_tokens_used
        CHECK (used_at IS NULL OR (
            used_at >= created_at
            AND used_at < expires_at
        ))
);

CREATE INDEX ix_refresh_tokens_session
    ON refresh_tokens (session_id);

CREATE UNIQUE INDEX ux_refresh_tokens_one_unused_per_session
    ON refresh_tokens (session_id)
    WHERE used_at IS NULL;

CREATE TABLE user_progress (
    user_id        UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    total_xp       INTEGER NOT NULL DEFAULT 0,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_user_progress_xp CHECK (total_xp >= 0)
);

CREATE TABLE achievements (
    id              SMALLINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code            VARCHAR(100) NOT NULL UNIQUE,
    name            VARCHAR(100) NOT NULL,
    description     TEXT NOT NULL,
    xp_reward       INTEGER NOT NULL DEFAULT 0,
    icon_key        TEXT NOT NULL,
    unlocked_color  VARCHAR(7),
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT ck_achievements_xp CHECK (xp_reward >= 0),
    CONSTRAINT ck_achievements_color CHECK (
        unlocked_color IS NULL OR unlocked_color ~ '^#[0-9A-Fa-f]{6}$'
    )
);

CREATE TABLE user_achievements (
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    achievement_id  SMALLINT NOT NULL REFERENCES achievements(id) ON DELETE RESTRICT,
    unlocked_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, achievement_id)
);

-- B. Simulations (one active run per user; old runs remain archived)
CREATE TABLE simulation_runs (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id           UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    initial_cash_usd  NUMERIC(20,2) NOT NULL,
    cash_balance_usd  NUMERIC(20,2) NOT NULL,
    started_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    ended_at          TIMESTAMPTZ,
    final_value_usd   NUMERIC(20,2),
    CONSTRAINT ck_sim_initial_cash CHECK (initial_cash_usd BETWEEN 100 AND 20000),
    CONSTRAINT ck_sim_cash_nonnegative CHECK (cash_balance_usd >= 0),
    CONSTRAINT ck_sim_end_after_start CHECK (ended_at IS NULL OR ended_at >= started_at),
    CONSTRAINT ck_sim_final_value CHECK (final_value_usd IS NULL OR final_value_usd >= 0),
    CONSTRAINT ck_sim_no_final_value_while_active CHECK (
        ended_at IS NOT NULL OR final_value_usd IS NULL
    )
);

-- A partial unique index is the reliable DB-level guard against two active runs.
CREATE UNIQUE INDEX ux_sim_one_active_per_user
    ON simulation_runs (user_id)
    WHERE ended_at IS NULL;

CREATE INDEX ix_sim_user_start ON simulation_runs (user_id, started_at DESC);

-- C. Instrument catalog and current price quotes
CREATE TABLE asset_types (
    code          VARCHAR(20) PRIMARY KEY,
    display_name  VARCHAR(50) NOT NULL
);

INSERT INTO asset_types(code, display_name) VALUES
    ('STOCK', 'Stocks'),
    ('ETF', 'ETFs'),
    ('CURRENCY', 'Currencies'),
    ('CRYPTO', 'Cryptocurrencies'),
    ('METAL', 'Metals');

CREATE TABLE assets (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    type_code       VARCHAR(20) NOT NULL REFERENCES asset_types(code) ON DELETE RESTRICT,
    ticker          VARCHAR(30) NOT NULL,
    name            VARCHAR(150) NOT NULL,
    market_code     VARCHAR(30) NOT NULL,
    quote_currency  VARCHAR(3) NOT NULL DEFAULT 'USD',
    unit            VARCHAR(30) NOT NULL,
    quantity_step   NUMERIC(28,12) NOT NULL,
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_assets_market_instrument UNIQUE (type_code, market_code, ticker),
    CONSTRAINT ck_assets_positive_step CHECK (quantity_step > 0),
    CONSTRAINT ck_assets_quote_currency CHECK (quote_currency ~ '^[A-Z]{3}$')
);

CREATE INDEX ix_assets_ticker ON assets (ticker);

-- price_usd always means USD per one unit (share, coin, ounce, etc.).
-- Even if an asset is originally quoted in another currency, convert it to USD
-- on ingestion; the original quote currency is retained as metadata in assets.
CREATE TABLE asset_quotes (
    asset_id        UUID PRIMARY KEY REFERENCES assets(id) ON DELETE CASCADE,
    price_usd       NUMERIC(24,10) NOT NULL,
    day_change_pct  NUMERIC(12,6),
    change_basis    VARCHAR(20),
    quoted_at       TIMESTAMPTZ NOT NULL,
    source          VARCHAR(50) NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_asset_quotes_price CHECK (price_usd > 0),
    CONSTRAINT ck_asset_quotes_change_pair CHECK (
        (day_change_pct IS NULL AND change_basis IS NULL)
        OR (day_change_pct IS NOT NULL AND change_basis IS NOT NULL)
    ),
    CONSTRAINT ck_asset_quotes_basis CHECK (
        change_basis IS NULL OR change_basis IN ('PREVIOUS_CLOSE', 'ROLLING_24H', 'OTHER')
    )
);

-- D. Positions and executed trades
-- A holding is a mutable, current-state projection of immutable transaction data.
-- The two close_* columns freeze final per-asset valuations when a run is archived.
CREATE TABLE holdings (
    simulation_id       UUID NOT NULL REFERENCES simulation_runs(id) ON DELETE CASCADE,
    asset_id            UUID NOT NULL REFERENCES assets(id) ON DELETE RESTRICT,
    quantity            NUMERIC(28,12) NOT NULL,
    average_cost_usd    NUMERIC(24,10) NOT NULL,
    close_price_usd     NUMERIC(24,10),
    close_value_usd     NUMERIC(20,2),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (simulation_id, asset_id),
    CONSTRAINT ck_holdings_positive_quantity CHECK (quantity > 0),
    CONSTRAINT ck_holdings_nonnegative_avg_cost CHECK (average_cost_usd >= 0),
    CONSTRAINT ck_holdings_close_price CHECK (close_price_usd IS NULL OR close_price_usd > 0),
    CONSTRAINT ck_holdings_close_value CHECK (close_value_usd IS NULL OR close_value_usd >= 0),
    CONSTRAINT ck_holdings_close_pair CHECK (
        (close_price_usd IS NULL AND close_value_usd IS NULL)
        OR (close_price_usd IS NOT NULL AND close_value_usd IS NOT NULL)
    )
);

CREATE INDEX ix_holdings_asset ON holdings(asset_id);

-- client_request_id is generated once per logical trade request and reused on retries.
CREATE TABLE transactions (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    simulation_id     UUID NOT NULL REFERENCES simulation_runs(id) ON DELETE CASCADE,
    asset_id          UUID NOT NULL REFERENCES assets(id) ON DELETE RESTRICT,
    client_request_id UUID NOT NULL,
    side              VARCHAR(4) NOT NULL,
    quantity          NUMERIC(28,12) NOT NULL,
    unit_price_usd    NUMERIC(24,10) NOT NULL,
    gross_amount_usd  NUMERIC(20,2) NOT NULL,
    fee_usd           NUMERIC(20,2) NOT NULL DEFAULT 0,
    executed_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_trades_request UNIQUE (simulation_id, client_request_id),
    CONSTRAINT ck_trades_side CHECK (side IN ('BUY', 'SELL')),
    CONSTRAINT ck_trades_qty CHECK (quantity > 0),
    CONSTRAINT ck_trades_price CHECK (unit_price_usd > 0),
    CONSTRAINT ck_trades_gross CHECK (gross_amount_usd > 0),
    CONSTRAINT ck_trades_fee CHECK (fee_usd >= 0),
    CONSTRAINT ck_trades_sell_net CHECK (side <> 'SELL' OR fee_usd <= gross_amount_usd),
    CONSTRAINT ck_trades_gross_matches CHECK (
        gross_amount_usd = round(quantity * unit_price_usd, 2)
    )
);

CREATE INDEX ix_trades_sim_time ON transactions (simulation_id, executed_at DESC);
CREATE INDEX ix_trades_asset ON transactions (asset_id);

-- E. One end-of-day valuation per simulation and local calendar date.
-- Snapshot date is defined by the scheduler in the Europe/Kyiv time zone.
-- A closing valuation at Reset is stored separately in simulation_runs.final_value_usd
-- and holdings.close_{price,value}_usd, not as an extra intraday chart point.
CREATE TABLE portfolio_snapshots (
    simulation_id       UUID NOT NULL REFERENCES simulation_runs(id) ON DELETE CASCADE,
    snapshot_date       DATE NOT NULL,
    cash_balance_usd    NUMERIC(20,2) NOT NULL,
    holdings_value_usd  NUMERIC(20,2),
    total_value_usd     NUMERIC(20,2),
    valuation_status    VARCHAR(16) NOT NULL,
    recorded_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (simulation_id, snapshot_date),
    CONSTRAINT ck_snap_cash CHECK (cash_balance_usd >= 0),
    CONSTRAINT ck_snap_holdings CHECK (holdings_value_usd IS NULL OR holdings_value_usd >= 0),
    CONSTRAINT ck_snap_total CHECK (total_value_usd IS NULL OR total_value_usd >= 0),
    CONSTRAINT ck_snap_valuation CHECK (
        (valuation_status = 'UNAVAILABLE' AND holdings_value_usd IS NULL AND total_value_usd IS NULL)
        OR
        (valuation_status IN ('COMPLETE', 'STALE_QUOTES')
         AND holdings_value_usd IS NOT NULL
         AND total_value_usd IS NOT NULL
         AND total_value_usd = cash_balance_usd + holdings_value_usd)
    )
);

COMMIT;

-- Backend invariants not enforceable with these CHECK constraints alone:
-- 1. Serialize buy/sell/reset for a run (lock simulation_runs row FOR UPDATE).
-- 2. Reject trades on ended runs; reject asset trading if is_active=false.
-- 3. Check sell quantity <= owned quantity; reject insufficient cash.
-- 4. Check quantity is a multiple of assets.quantity_step.
-- 5. Always insert a trade AND update cash/holdings in the same transaction.
-- 6. On reset, snapshot each surviving holding at a fixed closing quote,
--    set final_value_usd (or leave NULL if reliable valuation is unavailable),
--    set ended_at, then create a new active run atomically.
-- 7. Never modify archived transactions, holdings or daily snapshots in normal
--    application flows. Permit deletion only when deleting the whole account.
-- 8. Insert user_progress at account creation. For achievements, use
--    INSERT ... ON CONFLICT DO NOTHING and award XP only after a new unlock.
-- 9. Snapshot only active runs at local day-end, and do not treat missing prices
--    as zero. Ensure the schedule / calendar date handles Kyiv DST.

-- Authentication invariants:
-- 1. Create a session and its initial refresh token atomically.
-- 2. Store only SHA-256 hashes of refresh tokens.
-- 3. Enforce a 365-day absolute session lifetime.
-- 4. Enforce a 30-day sliding refresh token lifetime,
--    capped by the absolute session expiration.
-- 5. Serialize refresh and revocation operations per session
--    by locking the auth_sessions row FOR UPDATE.
-- 6. Rotate refresh tokens atomically.
-- 7. Revoke the session on reuse of a consumed refresh token.
-- 8. Retain consumed tokens until the session expires.
-- 9. Revoke all user sessions on password change.
-- 10. Simulation reset must not affect authentication sessions.
