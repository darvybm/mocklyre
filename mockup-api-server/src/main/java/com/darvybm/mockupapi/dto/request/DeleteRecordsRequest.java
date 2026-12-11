package com.darvybm.mockupapi.dto.request;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record DeleteRecordsRequest(
    @ArraySchema(
            schema = @Schema(types = {"string", "number"}),
            arraySchema = @Schema(description = "Values of the id field of the records to delete."))
        @NotNull
        @Size(max = 1000)
        List<Object> ids) {}
