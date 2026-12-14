-- Data versions: a resource's real records are the rows of the dataset it points to. An action
-- that replaces them all (regenerate, import, restore) writes the new rows to a fresh dataset and
-- moves the pointer, so the old rows are never copied or deleted while the user waits: they
-- become the automatic snapshot of the action, or go to the trash, which a background task
-- empties a chunk at a time.
--
-- The nil UUID keeps meaning "the real list" in the code, so no stored dataset may be nil: each
-- resource gets a dataset of its own and its records move there, once.
ALTER TABLE resources ADD COLUMN live_dataset UUID;
UPDATE resources SET live_dataset = gen_random_uuid();
ALTER TABLE resources ALTER COLUMN live_dataset SET NOT NULL;

UPDATE resource_records r SET dataset = s.live_dataset
FROM resources s
WHERE s.id = r.resource_id AND r.dataset = '00000000-0000-0000-0000-000000000000';

-- A snapshot resource keeps its records either as its own rows (snapshot_records, as manual
-- snapshots and imported files do) or by pointing to a dataset of the resource that is no longer
-- live (automatic snapshots). "partial" marks a dataset that holds only the records an action
-- took away, such as a bulk delete, rather than the whole list.
ALTER TABLE snapshot_resources
    ADD COLUMN resource_id UUID,
    ADD COLUMN dataset     UUID,
    ADD COLUMN partial     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT fk_snapshot_resources_resource FOREIGN KEY (resource_id) REFERENCES resources (id)
        ON DELETE CASCADE;

-- Datasets nobody points to any more, waiting to be deleted in the background, one row per
-- resource so each delete goes through the resource's index.
CREATE TABLE dataset_trash (
    dataset     UUID                     NOT NULL,
    resource_id UUID                     NOT NULL,
    queued_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX ix_dataset_trash_queued ON dataset_trash (queued_at);

-- With no record left in the nil dataset, this index would cover every row and slow every write.
-- A dataset is always reached through its resource, by the (resource_id, dataset, ...) indexes.
DROP INDEX ix_resource_records_dataset;
