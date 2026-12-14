-- Records at scale: resources keep many thousands of records, so lists, filters, sorting and
-- searches run in the database instead of loading every record, and snapshots keep their records
-- as rows, so taking, restoring and comparing one copies rows in the database. Each resource of a
-- snapshot is numbered by its place in it.
CREATE TABLE snapshot_resources (
    snapshot_id UUID         NOT NULL,
    position    INTEGER      NOT NULL,
    name        VARCHAR(255) NOT NULL,
    base_path   VARCHAR(255) NOT NULL,
    id_field    VARCHAR(255) NOT NULL,
    CONSTRAINT pk_snapshot_resources PRIMARY KEY (snapshot_id, position),
    CONSTRAINT fk_snapshot_resources_snapshot FOREIGN KEY (snapshot_id) REFERENCES snapshots (id)
        ON DELETE CASCADE
);

CREATE TABLE snapshot_records (
    snapshot_id       UUID         NOT NULL,
    resource_position INTEGER      NOT NULL,
    position          BIGINT       NOT NULL,
    record_key        VARCHAR(255) NOT NULL,
    data              TEXT         NOT NULL,
    CONSTRAINT pk_snapshot_records PRIMARY KEY (snapshot_id, resource_position, position),
    CONSTRAINT fk_snapshot_records_resource FOREIGN KEY (snapshot_id, resource_position)
        REFERENCES snapshot_resources (snapshot_id, position) ON DELETE CASCADE
);

-- The snapshots taken so far move from one JSON text each to rows. JSON (not JSONB) keeps each
-- record's text as it was written.
INSERT INTO snapshot_resources (snapshot_id, position, name, base_path, id_field)
SELECT d.snapshot_id,
       r.ordinality,
       left(coalesce(r.value ->> 'name', r.value ->> 'basePath', ''), 255),
       left(coalesce(r.value ->> 'basePath', ''), 255),
       left(coalesce(r.value ->> 'idField', 'id'), 255)
FROM snapshot_data d,
     json_array_elements(d.data::json) WITH ORDINALITY AS r(value, ordinality);

INSERT INTO snapshot_records (snapshot_id, resource_position, position, record_key, data)
SELECT d.snapshot_id,
       r.ordinality,
       rec.ordinality,
       left(CASE json_typeof(rec.value -> coalesce(r.value ->> 'idField', 'id'))
                WHEN 'number' THEN regexp_replace(
                    rec.value ->> coalesce(r.value ->> 'idField', 'id'), '\.0+$', '')
                ELSE coalesce(rec.value ->> coalesce(r.value ->> 'idField', 'id'), '')
            END, 255),
       rec.value::text
FROM snapshot_data d,
     json_array_elements(d.data::json) WITH ORDINALITY AS r(value, ordinality),
     json_array_elements(r.value -> 'records') WITH ORDINALITY AS rec(value, ordinality);

DROP TABLE snapshot_data;
