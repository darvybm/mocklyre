package com.darvybm.mocklyre.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Renames a collection. When another one already has the new name, both become one.
 *
 * @param name the collection's current name
 * @param newName the name it takes
 */
public record CollectionRenameRequest(
    @NotBlank @Size(max = 100) String name, @NotBlank @Size(max = 100) String newName) {}
