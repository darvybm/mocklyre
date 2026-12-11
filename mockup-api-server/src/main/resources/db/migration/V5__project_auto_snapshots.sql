-- Automatic snapshots: taken before changes that replace many records at once (regenerate,
-- import, bulk delete, restore). Only the setting is stored for now; snapshots come later.
ALTER TABLE projects ADD COLUMN auto_snapshots BOOLEAN DEFAULT TRUE NOT NULL;
ALTER TABLE projects ADD COLUMN auto_snapshots_keep INTEGER DEFAULT 10 NOT NULL;
ALTER TABLE projects ADD CONSTRAINT ck_projects_auto_snapshots_keep
    CHECK (auto_snapshots_keep BETWEEN 1 AND 10);
