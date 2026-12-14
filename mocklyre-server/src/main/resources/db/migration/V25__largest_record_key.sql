-- The largest whole-number key of a list, read when a record is created without an id. Without this
-- index it took reading every record of the list. It has the same condition the query has, so lists
-- with other kinds of ids take no room in it.
CREATE INDEX ix_resource_records_number
    ON resource_records (resource_id, dataset, (record_key::bigint))
    WHERE record_key ~ '^-?[0-9]{1,18}$';
