package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.dto.request.ListFormat;
import com.darvybm.mocklyre.dto.request.ResourceFieldDto;
import com.darvybm.mocklyre.dto.webhook.WebhookTrigger;
import com.darvybm.mocklyre.model.enums.AuthType;
import com.darvybm.mocklyre.model.enums.ErrorFormat;
import com.darvybm.mocklyre.model.enums.HttpMethod;
import com.darvybm.mocklyre.model.enums.PaginationStyle;
import com.darvybm.mocklyre.model.enums.ResourceOperation;
import com.darvybm.mocklyre.model.enums.ResponseEnvelope;
import com.darvybm.mocklyre.model.enums.StreamChannel;
import com.darvybm.mocklyre.model.enums.WebhookSignatureStyle;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A project's docs: its resources, endpoints, streams and webhooks as whoever calls the mock needs
 * them, with examples and without secrets.
 */
public record DocsResponse(
    DocsProject project,
    @Schema(description = "Whether anyone with the link can read them at /docs/{publicId}.")
        boolean shared,
    List<DocsResource> resources,
    List<DocsEndpoint> endpoints,
    List<DocsStream> streams,
    List<DocsWebhook> webhooks) {

  public record DocsProject(
      String name,
      @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable String description,
      String publicId,
      DocsAuth auth,
      PaginationStyle paginationStyle,
      ResponseEnvelope responseEnvelope,
      ErrorFormat errorFormat) {}

  public record DocsAuth(
      AuthType type, @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable String apiKeyHeader) {}

  public record DocsResource(
      String name,
      @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable String icon,
      String basePath,
      String idField,
      List<ResourceFieldDto> fields,
      List<ResourceOperation> operations,
      int defaultPageSize,
      int maxPageSize,
      @Schema(
              requiredMode = RequiredMode.REQUIRED,
              description = "One of its records, as an example.")
          @Nullable Map<String, Object> sample,
      @Schema(description = "How its lists look; null when they follow the project.")
          @Nullable ListFormat listFormat) {}

  public record DocsEndpoint(
      UUID id,
      String name,
      @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable String description,
      HttpMethod method,
      String pathTemplate,
      @Schema(
              requiredMode = RequiredMode.REQUIRED,
              description =
                  "What a request needs to get in: the project's, its own, or null for nothing.")
          @Nullable DocsAuth auth,
      List<EndpointResponseDto> responses,
      @Schema(
              requiredMode = RequiredMode.REQUIRED,
              description = "Collection that groups it; null when it is in none.")
          @Nullable String collection) {}

  public record DocsStream(
      UUID id,
      String name,
      @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable String icon,
      String path,
      StreamChannel channel,
      List<ResourceFieldDto> fields,
      Map<String, Object> sample,
      int eventsPerMinute) {}

  public record DocsWebhook(
      String name,
      @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable String icon,
      WebhookTrigger trigger,
      String eventType,
      String method,
      @Schema(
              requiredMode = RequiredMode.REQUIRED,
              description = "Signature header and style (HMAC-SHA256), when deliveries are signed.")
          @Nullable DocsSignature signature,
      @Schema(requiredMode = RequiredMode.REQUIRED, description = "A body as deliveries carry it.")
          @Nullable Object sample) {}

  public record DocsSignature(String header, WebhookSignatureStyle style) {}
}
