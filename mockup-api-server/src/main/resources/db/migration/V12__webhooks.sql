-- Webhooks: requests the project's mock API sends to the app being built when something happens
-- (a record changes, a stream sends an event, a schedule ticks, or someone asks). What triggers
-- one and how its requests are made are JSON documents, stored as text to stay portable.
CREATE TABLE webhooks (
    id           UUID                     NOT NULL,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    version      BIGINT                   NOT NULL,
    project_id   UUID                     NOT NULL,
    name         VARCHAR(100)             NOT NULL,
    icon         VARCHAR(40),
    url          VARCHAR(2048)            NOT NULL,
    status       VARCHAR(20)              NOT NULL,
    control_key  VARCHAR(40)              NOT NULL,
    trigger      TEXT                     NOT NULL,
    content      TEXT                     NOT NULL,
    delivery     TEXT                     NOT NULL,
    signature    TEXT                     NOT NULL,
    chaos        TEXT                     NOT NULL,
    CONSTRAINT pk_webhooks PRIMARY KEY (id),
    CONSTRAINT uk_webhooks_control_key UNIQUE (control_key),
    CONSTRAINT fk_webhooks_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_webhooks_status CHECK (status IN ('ACTIVE', 'PAUSED'))
);

CREATE INDEX ix_webhooks_project ON webhooks (project_id, created_at);

-- Every attempt to deliver an event, with the request as sent and the app's answer. Kept for a
-- week and at most the newest thousand per webhook; one waiting to be retried is always kept.
CREATE TABLE webhook_deliveries (
    id              UUID                     NOT NULL,
    webhook_id      UUID                     NOT NULL,
    event_id        VARCHAR(40)              NOT NULL,
    event_type      VARCHAR(200)             NOT NULL,
    at              TIMESTAMP WITH TIME ZONE NOT NULL,
    attempt         INTEGER                  NOT NULL,
    max_attempts    INTEGER                  NOT NULL,
    status_code     INTEGER,
    duration_ms     INTEGER                  NOT NULL,
    outcome         VARCHAR(10)              NOT NULL,
    manual          BOOLEAN                  NOT NULL,
    chaos           VARCHAR(20),
    request         TEXT                     NOT NULL,
    response        TEXT,
    next_attempt_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_webhook_deliveries PRIMARY KEY (id),
    CONSTRAINT fk_webhook_deliveries_webhook FOREIGN KEY (webhook_id) REFERENCES webhooks (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_webhook_deliveries_outcome CHECK (outcome IN ('OK', 'FAILED', 'RETRYING'))
);

CREATE INDEX ix_webhook_deliveries_webhook_at ON webhook_deliveries (webhook_id, at DESC);
CREATE INDEX ix_webhook_deliveries_event ON webhook_deliveries (webhook_id, event_id);
CREATE INDEX ix_webhook_deliveries_retrying ON webhook_deliveries (next_attempt_at)
    WHERE outcome = 'RETRYING';

-- Attempts per webhook and hour (hours since the epoch, in UTC): the day's chart and today's
-- count, whatever the retention of the attempts themselves. Kept two days.
CREATE TABLE webhook_hours (
    webhook_id UUID    NOT NULL,
    hour       BIGINT  NOT NULL,
    ok         INTEGER NOT NULL,
    failed     INTEGER NOT NULL,
    CONSTRAINT pk_webhook_hours PRIMARY KEY (webhook_id, hour),
    CONSTRAINT fk_webhook_hours_webhook FOREIGN KEY (webhook_id) REFERENCES webhooks (id)
        ON DELETE CASCADE
);
