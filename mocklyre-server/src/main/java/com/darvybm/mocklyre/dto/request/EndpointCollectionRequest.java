package com.darvybm.mocklyre.dto.request;

import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** The collection a p-endpoint moves to; null or blank takes it out of any. */
public record EndpointCollectionRequest(@Size(max = 100) @Nullable String collection) {}
