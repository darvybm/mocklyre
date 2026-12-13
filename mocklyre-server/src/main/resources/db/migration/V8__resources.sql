-- Resources: collections of records a project's mock API serves with CRUD routes. Fields are a
-- JSON array and each record a JSON object, stored as text to stay portable. A record's key is the
-- value of the resource's id field as text; position orders the records, smallest first.
CREATE TABLE resources (
    id                UUID                     NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    version           BIGINT                   NOT NULL,
    project_id        UUID                     NOT NULL,
    name              VARCHAR(100)             NOT NULL,
    icon              VARCHAR(40),
    base_path         VARCHAR(255)             NOT NULL,
    id_field          VARCHAR(60)              NOT NULL,
    fields            TEXT                     NOT NULL,
    operations        VARCHAR(60)              NOT NULL,
    default_page_size INTEGER                  NOT NULL,
    max_page_size     INTEGER                  NOT NULL,
    delay_ms          INTEGER,
    CONSTRAINT pk_resources PRIMARY KEY (id),
    CONSTRAINT uk_resources_project_path UNIQUE (project_id, base_path),
    CONSTRAINT fk_resources_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_resources_page_sizes
        CHECK (max_page_size BETWEEN 1 AND 1000 AND default_page_size BETWEEN 1 AND max_page_size),
    CONSTRAINT ck_resources_delay CHECK (delay_ms IS NULL OR delay_ms BETWEEN 0 AND 10000)
);

CREATE TABLE resource_records (
    id          UUID         NOT NULL,
    resource_id UUID         NOT NULL,
    record_key  VARCHAR(255) NOT NULL,
    position    BIGINT       NOT NULL,
    data        TEXT         NOT NULL,
    CONSTRAINT pk_resource_records PRIMARY KEY (id),
    CONSTRAINT uk_resource_records_key UNIQUE (resource_id, record_key),
    CONSTRAINT fk_resource_records_resource FOREIGN KEY (resource_id) REFERENCES resources (id)
        ON DELETE CASCADE
);

CREATE INDEX ix_resource_records_position ON resource_records (resource_id, position);
