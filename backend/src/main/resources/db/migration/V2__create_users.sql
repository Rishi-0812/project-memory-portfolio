CREATE TABLE project_memory.users (
    id UUID PRIMARY KEY,
    email VARCHAR(254) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- The service stores trimmed lowercase emails. This index also protects
-- uniqueness if another writer later uses different casing or whitespace.
CREATE UNIQUE INDEX users_normalized_email_unique
    ON project_memory.users (lower(btrim(email)));
