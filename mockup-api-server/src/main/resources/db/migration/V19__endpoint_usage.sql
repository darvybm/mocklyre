-- Requests each endpoint answered per UTC day and response, kept apart from the inspector's logs,
-- which hold only the latest ones. A request answered by no particular response counts under the
-- nil UUID.
CREATE TABLE endpoint_usage (
    project_id  UUID    NOT NULL,
    endpoint_id UUID    NOT NULL,
    response_id UUID    NOT NULL,
    day         DATE    NOT NULL,
    requests    INTEGER NOT NULL,
    errors      INTEGER NOT NULL,
    latency_ms  BIGINT  NOT NULL,
    CONSTRAINT pk_endpoint_usage PRIMARY KEY (endpoint_id, day, response_id),
    CONSTRAINT fk_endpoint_usage_project FOREIGN KEY (project_id) REFERENCES projects (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_endpoint_usage_endpoint FOREIGN KEY (endpoint_id) REFERENCES mock_endpoints (id)
        ON DELETE CASCADE
);

CREATE INDEX idx_endpoint_usage_project_day ON endpoint_usage (project_id, day);

-- What the logs still hold becomes the first days of usage.
INSERT INTO endpoint_usage (project_id, endpoint_id, response_id, day, requests, errors, latency_ms)
SELECT l.project_id,
       l.endpoint_id,
       COALESCE(l.response_id, '00000000-0000-0000-0000-000000000000'),
       (l.handled_at AT TIME ZONE 'UTC')::date,
       count(*),
       count(*) FILTER (WHERE l.status >= 400),
       sum(l.duration_ms)
FROM request_logs l
JOIN mock_endpoints e ON e.id = l.endpoint_id AND e.project_id = l.project_id
GROUP BY 1, 2, 3, 4;
