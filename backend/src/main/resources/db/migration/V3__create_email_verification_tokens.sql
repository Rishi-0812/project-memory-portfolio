CREATE TABLE project_memory.email_verification_tokens (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES project_memory.users(id) ON DELETE CASCADE,
    token_hash CHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    CONSTRAINT verification_token_expiry CHECK (expires_at > created_at)
);

CREATE INDEX verification_tokens_user_created_idx
    ON project_memory.email_verification_tokens (user_id, created_at DESC);
