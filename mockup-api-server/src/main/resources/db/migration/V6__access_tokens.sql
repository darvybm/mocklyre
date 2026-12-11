-- Personal access tokens for the management API (scripts, CI, the CLI). Only a SHA-256 hash of
-- each token is stored; the prefix is its first characters, kept in clear to tell tokens apart.
CREATE TABLE access_tokens (
    id           UUID                     NOT NULL,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    version      BIGINT                   NOT NULL,
    user_id      UUID                     NOT NULL,
    name         VARCHAR(100)             NOT NULL,
    prefix       VARCHAR(20)              NOT NULL,
    token_hash   VARCHAR(64)              NOT NULL,
    last_used_at TIMESTAMP WITH TIME ZONE,
    expires_at   TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_access_tokens PRIMARY KEY (id),
    CONSTRAINT uk_access_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_access_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX ix_access_tokens_user ON access_tokens (user_id);
