-- Data and routes apart: a resource may hold data only (no operations) and look its own way in
-- lists, and an endpoint's response may take its data from a resource instead of a fixed body.
--
-- list_format: JSON of the resource's own paging and list body; null follows the project.
-- source_path: base path of the resource a response reads, kept apart from the rest of the source
-- (source, JSON) so the responses that read a resource are found when it moves or goes.
ALTER TABLE resources ADD COLUMN list_format TEXT;

ALTER TABLE endpoint_responses ADD COLUMN source_path VARCHAR(255);
ALTER TABLE endpoint_responses ADD COLUMN source TEXT;

CREATE INDEX idx_responses_source_path ON endpoint_responses (source_path)
    WHERE source_path IS NOT NULL;
