-- Sorting, filtering and checking unique values read fields of every record of a list. Doing it on
-- the JSON text parses all of it again for each field of each record; with many thousands it takes
-- over a second. Each record now has its fields parsed next to it. The text stays as the record
-- itself: it keeps the fields in the order they were written, which jsonb does not.
--
-- The database fills the column, so whatever writes records (one, a COPY, a copy between datasets)
-- has it without doing anything. A null character is left out: jsonb has no way to hold one.
CREATE FUNCTION record_fields(data TEXT) RETURNS JSONB
    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT
    RETURN (CASE
        WHEN strpos(data, '\u0000') = 0 THEN data
        ELSE regexp_replace(data, '(^|[^\\])((\\\\)*)(\\u0000)+', '\1\2', 'g')
    END)::jsonb;

ALTER TABLE resource_records
    ADD COLUMN fields JSONB GENERATED ALWAYS AS (record_fields(data)) STORED;
