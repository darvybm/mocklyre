-- Scenarios: situations that change several parts of a project at once (its data, the network,
-- access, forced responses, streams and webhooks), served to every request while one is active
-- or to a single request that names it in the X-Mockup-Scenario header. Its parts are JSON
-- documents, stored as text to stay portable.
CREATE TABLE scenarios (
    id         UUID                     NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version    BIGINT                   NOT NULL,
    project_id UUID                     NOT NULL,
    name       VARCHAR(80)              NOT NULL,
    slug       VARCHAR(40)              NOT NULL,
    active     BOOLEAN                  NOT NULL,
    preset     VARCHAR(30),
    data       TEXT,
    network    TEXT,
    auth       VARCHAR(20),
    endpoints  TEXT                     NOT NULL,
    streams    TEXT                     NOT NULL,
    webhooks   TEXT                     NOT NULL,
    CONSTRAINT pk_scenarios PRIMARY KEY (id),
    CONSTRAINT uk_scenarios_slug UNIQUE (project_id, slug),
    CONSTRAINT fk_scenarios_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_scenarios_auth CHECK (auth IS NULL OR auth IN ('UNAUTHORIZED', 'EXPIRED', 'FORBIDDEN'))
);

-- At most one scenario of a project serves every request.
CREATE UNIQUE INDEX uk_scenarios_active ON scenarios (project_id) WHERE active;

-- Sequences of scenarios: steps that each serve a scenario (or the project as it is) for a while.
-- Where a running one is comes from when it started, so it picks up again after a restart.
CREATE TABLE scenario_sequences (
    id         UUID                     NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version    BIGINT                   NOT NULL,
    project_id UUID                     NOT NULL,
    name       VARCHAR(80)              NOT NULL,
    steps      TEXT                     NOT NULL,
    loop       BOOLEAN                  NOT NULL,
    running    BOOLEAN                  NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_scenario_sequences PRIMARY KEY (id),
    CONSTRAINT fk_scenario_sequences_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE
);

CREATE INDEX ix_scenario_sequences_project ON scenario_sequences (project_id, created_at);

-- A scenario with data of its own keeps its records apart from the real ones: the dataset is the
-- scenario's id, and the real records keep the nil UUID. Writes while a scenario serves go to its
-- dataset, so switching it off leaves the real records as they were.
ALTER TABLE resource_records
    ADD COLUMN dataset UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';

ALTER TABLE resource_records DROP CONSTRAINT uk_resource_records_key;
ALTER TABLE resource_records
    ADD CONSTRAINT uk_resource_records_key UNIQUE (resource_id, dataset, record_key);

DROP INDEX ix_resource_records_position;
CREATE INDEX ix_resource_records_position ON resource_records (resource_id, dataset, position);
CREATE INDEX ix_resource_records_dataset ON resource_records (dataset)
    WHERE dataset <> '00000000-0000-0000-0000-000000000000';
