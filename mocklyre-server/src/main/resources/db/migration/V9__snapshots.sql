-- Snapshots: the records of every resource of a project at a moment, to restore or compare them
-- later. The data, a JSON array of {name, basePath, idField, records} stored as text, has a table
-- of its own so lists of snapshots never load it.
CREATE TABLE snapshots (
    id             UUID                     NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    version        BIGINT                   NOT NULL,
    project_id     UUID                     NOT NULL,
    name           VARCHAR(80)              NOT NULL,
    kind           VARCHAR(10)              NOT NULL,
    action         VARCHAR(20),
    action_target  VARCHAR(100),
    resource_count INTEGER                  NOT NULL,
    record_count   INTEGER                  NOT NULL,
    size_bytes     BIGINT                   NOT NULL,
    CONSTRAINT pk_snapshots PRIMARY KEY (id),
    CONSTRAINT fk_snapshots_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_snapshots_kind CHECK (kind IN ('MANUAL', 'AUTO')),
    CONSTRAINT ck_snapshots_action
        CHECK (action IS NULL OR action IN ('REGENERATE', 'IMPORT', 'DELETE_RECORDS', 'RESTORE'))
);

CREATE INDEX ix_snapshots_project ON snapshots (project_id, created_at);

CREATE TABLE snapshot_data (
    snapshot_id UUID NOT NULL,
    data        TEXT NOT NULL,
    CONSTRAINT pk_snapshot_data PRIMARY KEY (snapshot_id),
    CONSTRAINT fk_snapshot_data_snapshot FOREIGN KEY (snapshot_id) REFERENCES snapshots (id)
        ON DELETE CASCADE
);
