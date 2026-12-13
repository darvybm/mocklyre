-- Streams: live events a project's mock API sends over SSE or WebSocket at its path. What the
-- events carry and how they go (fields, source, notices, rhythm, chaos, replay) is one JSON
-- document, stored as text to stay portable; the events themselves are never stored.
CREATE TABLE streams (
    id                UUID                     NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    version           BIGINT                   NOT NULL,
    project_id        UUID                     NOT NULL,
    name              VARCHAR(100)             NOT NULL,
    icon              VARCHAR(40),
    path              VARCHAR(255)             NOT NULL,
    channel           VARCHAR(20)              NOT NULL,
    status            VARCHAR(20)              NOT NULL,
    source            VARCHAR(20)              NOT NULL,
    control_key       VARCHAR(40)              NOT NULL,
    definition        TEXT                     NOT NULL,
    -- One event as sent and one of each notice, made when the definition changes.
    sample            TEXT                     NOT NULL,
    notice_samples    TEXT                     NOT NULL,
    -- The chart's starting values, until live ones replace them.
    recent            TEXT                     NOT NULL,
    -- Progress towards the rhythm's stop and the replay's place, as of the last change.
    run               TEXT,
    playback          TEXT,
    CONSTRAINT pk_streams PRIMARY KEY (id),
    CONSTRAINT uk_streams_project_path UNIQUE (project_id, path),
    CONSTRAINT uk_streams_control_key UNIQUE (control_key),
    CONSTRAINT fk_streams_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_streams_channel CHECK (channel IN ('SSE', 'WEBSOCKET')),
    CONSTRAINT ck_streams_status CHECK (status IN ('RUNNING', 'PAUSED')),
    CONSTRAINT ck_streams_source CHECK (source IN ('FIELDS', 'RESOURCE', 'REPLAY'))
);

-- Files of events uploaded to play back: each event on a line as {"t": epoch ms or null,
-- "event": {...}}, already read and checked.
CREATE TABLE stream_replay_files (
    id               UUID                     NOT NULL,
    stream_id        UUID                     NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    name             VARCHAR(255)             NOT NULL,
    format           VARCHAR(10)              NOT NULL,
    events           INTEGER                  NOT NULL,
    duration_seconds INTEGER,
    skipped          TEXT                     NOT NULL,
    sample           TEXT                     NOT NULL,
    content          TEXT                     NOT NULL DEFAULT '',
    CONSTRAINT pk_stream_replay_files PRIMARY KEY (id),
    CONSTRAINT fk_stream_replay_files_stream FOREIGN KEY (stream_id) REFERENCES streams (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_stream_replay_files_format CHECK (format IN ('NDJSON', 'CSV'))
);

CREATE INDEX ix_stream_replay_files_stream ON stream_replay_files (stream_id, created_at);

-- Minutes of a stream's events kept on request; the content, NDJSON of {"at", "event"}, is
-- written when the recording ends.
CREATE TABLE stream_recordings (
    id          UUID                     NOT NULL,
    stream_id   UUID                     NOT NULL,
    started_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    ended_at    TIMESTAMP WITH TIME ZONE,
    events      INTEGER                  NOT NULL,
    status      VARCHAR(20)              NOT NULL,
    stopped_by  VARCHAR(10),
    content     TEXT                     NOT NULL DEFAULT '',
    CONSTRAINT pk_stream_recordings PRIMARY KEY (id),
    CONSTRAINT fk_stream_recordings_stream FOREIGN KEY (stream_id) REFERENCES streams (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_stream_recordings_status CHECK (status IN ('RECORDING', 'DONE')),
    CONSTRAINT ck_stream_recordings_stopped_by CHECK (stopped_by IS NULL OR stopped_by IN ('USER', 'LIMIT'))
);

CREATE INDEX ix_stream_recordings_stream ON stream_recordings (stream_id, started_at);
