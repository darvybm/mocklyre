package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.model.enums.UserRole;
import java.time.Instant;
import java.util.UUID;

public record UserResponse(
    UUID id,
    String name,
    String username,
    String email,
    UserRole role,
    boolean enabled,
    Instant createdAt,
    Instant updatedAt) {}
