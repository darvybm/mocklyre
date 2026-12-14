package com.darvybm.mocklyre.dto.response;

import java.util.List;

public record SnapshotCompareResponse(List<SnapshotResourceDiff> resources) {}
