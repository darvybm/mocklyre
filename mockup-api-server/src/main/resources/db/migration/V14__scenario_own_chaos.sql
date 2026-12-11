-- A scenario can leave out the latency, failures and chaos each part has of its own.
ALTER TABLE scenarios ADD COLUMN ignore_own_chaos BOOLEAN NOT NULL DEFAULT FALSE;
