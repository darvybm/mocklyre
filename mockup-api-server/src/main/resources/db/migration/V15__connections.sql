-- Connections: how a project reaches an outside service (Kafka, RabbitMQ, ClickHouse...). The
-- settings that are not secret are a JSON object; the secrets are a JSON object encrypted with the
-- server's key (AES-GCM), never sent back and never exported.
CREATE TABLE connections (
    id             UUID                     NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    version        BIGINT                   NOT NULL,
    project_id     UUID                     NOT NULL,
    name           VARCHAR(80)              NOT NULL,
    kind           VARCHAR(40)              NOT NULL,
    settings       TEXT                     NOT NULL,
    secrets        TEXT                     NOT NULL,
    status         VARCHAR(20)              NOT NULL,
    last_error     VARCHAR(500),
    last_tested_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_connections PRIMARY KEY (id),
    CONSTRAINT fk_connections_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_connections_status CHECK (status IN ('UNTESTED', 'OK', 'ERROR'))
);

CREATE INDEX ix_connections_project ON connections (project_id, created_at);

-- Destinations: where a stream's events, a resource's record changes or a webhook's deliveries are
-- also sent, through a connection. Exactly one owner; it goes when its owner goes. A connection in
-- use cannot be deleted (checked at the end of the statement, so deleting the project takes both).
CREATE TABLE destinations (
    id                UUID                     NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    version           BIGINT                   NOT NULL,
    project_id        UUID                     NOT NULL,
    stream_id         UUID,
    resource_id       UUID,
    webhook_id        UUID,
    connection_id     UUID                     NOT NULL,
    enabled           BOOLEAN                  NOT NULL,
    target            VARCHAR(200)             NOT NULL,
    format            VARCHAR(10)              NOT NULL,
    partition_key     VARCHAR(200),
    batch_size        INTEGER                  NOT NULL,
    batch_interval_ms INTEGER                  NOT NULL,
    compression       VARCHAR(10)              NOT NULL,
    apply_chaos       BOOLEAN                  NOT NULL,
    operations        VARCHAR(40),
    sent_count        BIGINT                   NOT NULL,
    CONSTRAINT pk_destinations PRIMARY KEY (id),
    CONSTRAINT fk_destinations_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_destinations_stream FOREIGN KEY (stream_id) REFERENCES streams (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_destinations_resource FOREIGN KEY (resource_id) REFERENCES resources (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_destinations_webhook FOREIGN KEY (webhook_id) REFERENCES webhooks (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_destinations_connection FOREIGN KEY (connection_id) REFERENCES connections (id),
    CONSTRAINT ck_destinations_owner CHECK (num_nonnulls(stream_id, resource_id, webhook_id) = 1),
    CONSTRAINT ck_destinations_format CHECK (format IN ('JSON', 'NDJSON', 'CSV', 'AVRO')),
    CONSTRAINT ck_destinations_compression
        CHECK (compression IN ('NONE', 'GZIP', 'SNAPPY', 'LZ4', 'ZSTD'))
);

CREATE INDEX ix_destinations_project ON destinations (project_id);
CREATE INDEX ix_destinations_stream ON destinations (stream_id) WHERE stream_id IS NOT NULL;
CREATE INDEX ix_destinations_resource ON destinations (resource_id) WHERE resource_id IS NOT NULL;
CREATE INDEX ix_destinations_webhook ON destinations (webhook_id) WHERE webhook_id IS NOT NULL;
CREATE INDEX ix_destinations_connection ON destinations (connection_id);
