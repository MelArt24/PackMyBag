-- PackMyBag — Migration 002: Authentication sessions
-- Requires PostgreSQL schema v1.

BEGIN;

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

COMMIT;
