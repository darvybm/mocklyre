package com.darvybm.mockupapi.dto.response;

import java.util.List;

public record SnapshotCompareResponse(List<SnapshotResourceDiff> resources) {}
