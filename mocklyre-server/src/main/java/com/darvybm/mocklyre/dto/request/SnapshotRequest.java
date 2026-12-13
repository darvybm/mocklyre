package com.darvybm.mocklyre.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SnapshotRequest(@NotBlank @Size(max = 80) String name) {}
