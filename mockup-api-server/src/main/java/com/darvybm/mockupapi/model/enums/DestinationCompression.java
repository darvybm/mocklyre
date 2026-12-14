package com.darvybm.mockupapi.model.enums;

/** How a destination compresses each group of events it sends. */
public enum DestinationCompression {
  NONE,
  GZIP,
  SNAPPY,
  LZ4,
  ZSTD
}
