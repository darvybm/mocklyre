package com.darvybm.mockupapi.model.enums;

/**
 * How a destination writes events. PARQUET is not written by any service the server connects to
 * yet; it stays in the contract for the file stores to come.
 */
public enum DestinationFormat {
  JSON,
  NDJSON,
  CSV,
  AVRO,
  PARQUET
}
