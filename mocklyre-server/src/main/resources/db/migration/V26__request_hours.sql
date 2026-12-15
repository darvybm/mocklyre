-- Requests each project answered per hour (hours since the epoch, in UTC), kept apart from the
-- inspector's logs, which hold only the latest ones: the overview's chart of the last day. They are
-- counted by latency, rounded to two significant digits, to tell its 95th percentile.
CREATE TABLE request_hours (
    project_id UUID    NOT NULL,
    hour       BIGINT  NOT NULL,
    failed     BOOLEAN NOT NULL,
    latency_ms INTEGER NOT NULL,
    requests   INTEGER NOT NULL,
    CONSTRAINT pk_request_hours PRIMARY KEY (project_id, hour, failed, latency_ms),
    CONSTRAINT fk_request_hours_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE
);

-- What the logs still hold of the last day becomes its first hours.
INSERT INTO request_hours (project_id, hour, failed, latency_ms, requests)
SELECT project_id,
       floor(extract(epoch FROM handled_at) / 3600)::bigint,
       status >= 400,
       CASE WHEN duration_ms < 100 THEN duration_ms
            ELSE round(duration_ms::numeric, 2 - length(duration_ms::text))::int END,
       count(*)
FROM request_logs
WHERE handled_at >= now() - INTERVAL '24 hours'
GROUP BY 1, 2, 3, 4;
