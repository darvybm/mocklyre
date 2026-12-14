-- What a p-endpoint checks before answering (a request signature, failing the first calls), as
-- JSON, and the key tests send to its control endpoints.
ALTER TABLE mock_endpoints ADD COLUMN checks TEXT;
ALTER TABLE mock_endpoints ADD COLUMN control_key VARCHAR(40);
UPDATE mock_endpoints
SET control_key = 'ck_' || substr(md5(random()::text || id::text), 1, 24)
WHERE control_key IS NULL;
ALTER TABLE mock_endpoints ALTER COLUMN control_key SET NOT NULL;
CREATE INDEX idx_request_logs_endpoint ON request_logs (endpoint_id, handled_at DESC)
    WHERE endpoint_id IS NOT NULL;
