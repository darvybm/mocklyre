package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.DataLocale;
import com.darvybm.mockupapi.model.enums.ErrorFormat;
import com.darvybm.mockupapi.model.enums.NamingConvention;
import com.darvybm.mockupapi.model.enums.PaginationStyle;
import com.darvybm.mockupapi.model.enums.ResponseEnvelope;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record ProjectSettingsResponse(
    PaginationStyle paginationStyle,
    ResponseEnvelope responseEnvelope,
    NamingConvention namingConvention,
    ErrorFormat errorFormat,
    boolean corsEnabled,
    List<String> allowedOrigins,
    int defaultDelayMs,
    @Schema(
            description =
                "Whether a snapshot is taken before regenerating, importing, deleting several"
                    + " records or restoring.")
        boolean autoSnapshots,
    @Schema(
            description =
                "How many automatic snapshots are kept, from 1 to 10; older ones are dropped.")
        int autoSnapshotsKeep,
    @Schema(
            description =
                "Language and region of the generated data; it applies to records generated from"
                    + " then on.")
        DataLocale dataLocale) {}
