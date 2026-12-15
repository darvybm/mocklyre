package com.darvybm.mocklyre.model.entity;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Something a project's mock API answers with was saved or deleted.
 *
 * @param projectId null when it is no longer known, and it could be any project
 */
public record RoutesChangedEvent(@Nullable UUID projectId) {}
