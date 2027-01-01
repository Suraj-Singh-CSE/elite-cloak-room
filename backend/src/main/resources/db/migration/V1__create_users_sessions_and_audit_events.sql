-- Accounts, login sessions and the audit log. Written for PostgreSQL 16 and newer.
-- Never change this file once it is on develop: add a new V<n>__... file instead.
-- All times are timestamptz, stored in UTC. The API sets them from its own clock; the defaults are
-- only a fallback.
-- OTP codes are not stored here: they live in Redis, with an expiry.

-- ---------------------------------------------------------------------------------------------
-- users
-- ---------------------------------------------------------------------------------------------

CREATE TABLE users (
    id                  uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version             bigint      NOT NULL DEFAULT 0,
    full_name           text        NOT NULL,
    phone               text        NOT NULL,
    phone_verified_at   timestamptz,
    email               text,
    email_verified_at   timestamptz,
    password_hash       text,
    role                text        NOT NULL DEFAULT 'STUDENT',
    status              text        NOT NULL DEFAULT 'ACTIVE',
    failed_login_count  integer     NOT NULL DEFAULT 0,
    locked_until        timestamptz,
    password_changed_at timestamptz,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT users_full_name_check
        CHECK (full_name = btrim(full_name) AND char_length(full_name) BETWEEN 1 AND 100),
    -- E.164: a plus, a country code that does not start with 0, at most 15 digits in all.
    CONSTRAINT users_phone_check CHECK (phone ~ '^\+[1-9][0-9]{7,14}$'),
    CONSTRAINT users_phone_key UNIQUE (phone),
    CONSTRAINT users_email_check
        CHECK (char_length(email) <= 254 AND email ~ '^[^@[:space:]]+@[^@[:space:]]+$'),
    CONSTRAINT users_email_verified_at_check
        CHECK (email_verified_at IS NULL OR email IS NOT NULL),
    -- Only an Argon2id or BCrypt hash, optionally with the {id} prefix of Spring Security's
    -- DelegatingPasswordEncoder. A password that is not hashed cannot be stored by mistake.
    CONSTRAINT users_password_hash_check
        CHECK (password_hash ~ '^(\{[A-Za-z0-9@._-]+\})?\$(argon2id|2[aby])\$'
               AND char_length(password_hash) <= 255),
    CONSTRAINT users_password_changed_at_check
        CHECK (password_changed_at IS NULL OR password_hash IS NOT NULL),
    CONSTRAINT users_role_check CHECK (role IN ('STUDENT', 'STAFF', 'ADMIN')),
    CONSTRAINT users_status_check CHECK (status IN ('ACTIVE', 'LOCKED', 'DISABLED')),
    CONSTRAINT users_failed_login_count_check CHECK (failed_login_count >= 0),
    CONSTRAINT users_updated_at_check CHECK (updated_at >= created_at)
);

-- Case-insensitive: "A@x.in" and "a@x.in" are the same address. Several users may have no email.
CREATE UNIQUE INDEX users_email_lower_key ON users (lower(email));

COMMENT ON TABLE users IS
    'One row per person who can log in: students, staff and admins. Never deleted by the API for '
    'now; DISABLED switches an account off.';
COMMENT ON COLUMN users.id IS 'Random UUID (version 4), made by the API. Never a counting number.';
COMMENT ON COLUMN users.version IS 'Optimistic locking: an update of an older copy fails.';
COMMENT ON COLUMN users.phone IS 'E.164, for example +919876543210. Used to log in with an OTP.';
COMMENT ON COLUMN users.email IS 'Optional. Unique without regard to case.';
COMMENT ON COLUMN users.password_hash IS
    'Argon2id or BCrypt hash. NULL for an account that logs in with an OTP only. Never the password.';
COMMENT ON COLUMN users.status IS
    'ACTIVE, LOCKED (by staff or after too many failures) or DISABLED (switched off).';
COMMENT ON COLUMN users.failed_login_count IS 'Failed password logins since the last success.';
COMMENT ON COLUMN users.locked_until IS 'No password login before this time. NULL: no cool-down.';

-- ---------------------------------------------------------------------------------------------
-- sessions
-- ---------------------------------------------------------------------------------------------

CREATE TABLE sessions (
    id            uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version       bigint      NOT NULL DEFAULT 0,
    user_id       uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id     uuid        NOT NULL,
    token_hash    bytea       NOT NULL,
    replaced_by   uuid        REFERENCES sessions (id) ON DELETE SET NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    last_used_at  timestamptz,
    expires_at    timestamptz NOT NULL,
    revoked_at    timestamptz,
    revoke_reason text,
    user_agent    text,
    ip            inet,

    -- A SHA-256 hash is 32 bytes. The refresh token itself is never stored.
    CONSTRAINT sessions_token_hash_check CHECK (octet_length(token_hash) = 32),
    CONSTRAINT sessions_token_hash_key UNIQUE (token_hash),
    CONSTRAINT sessions_expires_at_check CHECK (expires_at > created_at),
    CONSTRAINT sessions_last_used_at_check CHECK (last_used_at >= created_at),
    CONSTRAINT sessions_revoked_check CHECK ((revoked_at IS NULL) = (revoke_reason IS NULL)),
    CONSTRAINT sessions_revoke_reason_check CHECK (revoke_reason IN (
        'LOGOUT', 'ROTATED', 'REUSE_DETECTED', 'PASSWORD_CHANGED', 'ACCOUNT_LOCKED', 'ADMIN')),
    -- A session is replaced only when its token is rotated, which also ends it.
    CONSTRAINT sessions_replaced_by_check
        CHECK (replaced_by IS NULL
               OR (replaced_by <> id AND revoke_reason IS NOT NULL AND revoke_reason = 'ROTATED')),
    CONSTRAINT sessions_user_agent_check CHECK (char_length(user_agent) <= 512)
);

CREATE INDEX sessions_user_id_idx ON sessions (user_id);
CREATE INDEX sessions_family_id_idx ON sessions (family_id);
CREATE INDEX sessions_expires_at_idx ON sessions (expires_at);
-- For ON DELETE SET NULL of replaced_by, which would otherwise read the whole table.
CREATE INDEX sessions_replaced_by_idx ON sessions (replaced_by) WHERE replaced_by IS NOT NULL;

COMMENT ON TABLE sessions IS
    'One row per refresh token. Rotating a token ends its row and starts a new one in the same '
    'family; a token that is used again after rotation ends the whole family.';
COMMENT ON COLUMN sessions.token_hash IS
    'SHA-256 of the refresh token. The token is random, so a fast hash is enough.';
COMMENT ON COLUMN sessions.family_id IS 'The same for every rotation of one login.';
COMMENT ON COLUMN sessions.replaced_by IS 'The session whose token replaced this one.';
COMMENT ON COLUMN sessions.revoked_at IS 'When the session ended before its expiry. NULL: active.';
COMMENT ON COLUMN sessions.user_agent IS 'User-Agent header at login, cut to 512 characters.';
COMMENT ON COLUMN sessions.ip IS 'Address of the client at login, as seen by the API.';

-- ---------------------------------------------------------------------------------------------
-- audit_events
-- ---------------------------------------------------------------------------------------------

CREATE TABLE audit_events (
    id         bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    uuid        REFERENCES users (id) ON DELETE SET NULL,
    type       text        NOT NULL,
    ip         inet,
    user_agent text,
    detail     jsonb       NOT NULL DEFAULT '{}',
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT audit_events_type_check CHECK (type IN (
        'SIGN_UP',
        'PHONE_VERIFIED',
        'EMAIL_VERIFIED',
        'OTP_SENT',
        'OTP_FAILED',
        'LOGIN_SUCCEEDED',
        'LOGIN_FAILED',
        'LOGOUT',
        'REFRESH_TOKEN_REUSED',
        'SESSION_REVOKED',
        'PASSWORD_CHANGED',
        'ACCOUNT_LOCKED',
        'ACCOUNT_UNLOCKED',
        'ACCOUNT_DISABLED',
        'PROFILE_UPDATED',
        'ROLE_CHANGED')),
    CONSTRAINT audit_events_detail_check
        CHECK (jsonb_typeof(detail) = 'object' AND octet_length(detail::text) <= 2048),
    CONSTRAINT audit_events_user_agent_check CHECK (char_length(user_agent) <= 512)
);

CREATE INDEX audit_events_user_id_created_at_idx ON audit_events (user_id, created_at);
CREATE INDEX audit_events_created_at_idx ON audit_events (created_at);

COMMENT ON TABLE audit_events IS
    'What happened to accounts and sessions, and when. Rows are never changed; only user_id is '
    'cleared when the user is deleted. Never holds passwords, OTP codes or tokens.';
COMMENT ON COLUMN audit_events.id IS 'Counting number. It never leaves the server.';
COMMENT ON COLUMN audit_events.user_id IS 'The account concerned. NULL if unknown or deleted.';
COMMENT ON COLUMN audit_events.detail IS
    'Small JSON object with extra facts, at most 2 KB. Checked by AuditLog before it is written.';

-- Rows are written once. The only change allowed is the one that ON DELETE SET NULL makes.
CREATE FUNCTION audit_events_refuse_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF NEW.user_id IS NULL
        AND OLD.user_id IS NOT NULL
        AND (NEW.id, NEW.type, NEW.ip, NEW.user_agent, NEW.detail, NEW.created_at)
            IS NOT DISTINCT FROM
            (OLD.id, OLD.type, OLD.ip, OLD.user_agent, OLD.detail, OLD.created_at) THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'audit_events rows cannot be changed' USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER audit_events_append_only
    BEFORE UPDATE ON audit_events
    FOR EACH ROW EXECUTE FUNCTION audit_events_refuse_change();
