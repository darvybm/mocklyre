package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** A snapshot as a file: what export gives and import takes. */
public record SnapshotFile(
    @Schema(allowableValues = FORMAT) String format,
    int version,
    String name,
    Instant createdAt,
    List<SnapshotFileResource> resources) {

  public static final String FORMAT = "mockupapi.snapshot";
  public static final int VERSION = 1;

  public record SnapshotFileResource(
      String name, String basePath, List<Map<String, Object>> records) {}
}
