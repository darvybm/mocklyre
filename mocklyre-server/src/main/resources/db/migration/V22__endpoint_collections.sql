-- Collections group p-endpoints by name; they change no route or setting.
ALTER TABLE mock_endpoints ADD COLUMN collection VARCHAR(100);

CREATE INDEX idx_endpoints_collection ON mock_endpoints (project_id, collection)
    WHERE collection IS NOT NULL;
