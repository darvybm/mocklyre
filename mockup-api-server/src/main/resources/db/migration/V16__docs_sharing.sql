-- Whether anyone with the project's public id can read its docs, without signing in.
ALTER TABLE projects ADD COLUMN docs_shared BOOLEAN NOT NULL DEFAULT FALSE;
