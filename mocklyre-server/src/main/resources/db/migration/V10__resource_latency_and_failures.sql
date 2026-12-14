-- A resource's latency becomes a range, as an endpoint response's is, and it may fail on purpose:
-- a share of its calls answer with an error code instead of touching the records. Both ends of the
-- range are null when the resource takes the project's default latency.
ALTER TABLE resources ADD COLUMN delay_min_ms INTEGER;
ALTER TABLE resources ADD COLUMN delay_max_ms INTEGER;
ALTER TABLE resources ADD COLUMN failure_rate INTEGER DEFAULT 0 NOT NULL;
ALTER TABLE resources ADD COLUMN failure_status_code INTEGER DEFAULT 503 NOT NULL;

UPDATE resources SET delay_min_ms = delay_ms, delay_max_ms = delay_ms;

ALTER TABLE resources DROP CONSTRAINT ck_resources_delay;
ALTER TABLE resources DROP COLUMN delay_ms;

ALTER TABLE resources ADD CONSTRAINT ck_resources_delay CHECK (
    (delay_min_ms IS NULL AND delay_max_ms IS NULL)
    OR (delay_min_ms BETWEEN 0 AND 10000 AND delay_max_ms BETWEEN delay_min_ms AND 10000));
ALTER TABLE resources ADD CONSTRAINT ck_resources_failures
    CHECK (failure_rate BETWEEN 0 AND 100 AND failure_status_code BETWEEN 400 AND 599);
