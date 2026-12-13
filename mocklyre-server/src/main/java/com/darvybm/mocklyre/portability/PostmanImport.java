package com.darvybm.mocklyre.portability;

import com.darvybm.mocklyre.portability.ImportedPieces.Response;
import com.darvybm.mocklyre.webhook.WebhookJson;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A Postman collection, v2.0 or v2.1, as a Mocklyre document: each request becomes a p-endpoint
 * that answers its saved examples, or 200 with {} without them. Folders become collections, nested
 * ones joined as "Pedidos / Admin".
 */
@Component
@RequiredArgsConstructor
public class PostmanImport {

  private static final int MAX_DEPTH = 10;

  private final JsonMapper mapper;
  private final WebhookJson printer;

  /** Whether the document is a Postman collection. */
  public static boolean isPostman(JsonNode tree) {
    JsonNode info = tree.path("info");
    String schema = info.path("schema").asString("");
    return tree.path("item").isArray()
        && (schema.contains("getpostman.com")
            || schema.contains("postman.com")
            || info.has("_postman_id"));
  }

  public Translated translate(JsonNode document) {
    ImportedPieces pieces = new ImportedPieces(mapper, printer);
    items(document.path("item"), List.of(), pieces, 0);
    JsonNode info = document.path("info");
    return new Translated(
        pieces.document(info.path("name").asString("Postman"), text(info.path("description"))),
        pieces.warnings());
  }

  private void items(JsonNode items, List<String> folders, ImportedPieces pieces, int depth) {
    if (depth > MAX_DEPTH) {
      return;
    }
    for (JsonNode item : items) {
      if (item.path("item").isArray()) {
        List<String> inner = new ArrayList<>(folders);
        inner.add(item.path("name").asString("").strip());
        items(item.get("item"), inner, pieces, depth + 1);
      } else if (item.has("request")) {
        request(item, folders, pieces);
      }
    }
  }

  private void request(JsonNode item, List<String> folders, ImportedPieces pieces) {
    JsonNode request = item.get("request");
    String method = request.isString() ? "GET" : request.path("method").asString("GET");
    String path = ImportedPieces.template(path(request.isString() ? request : request.path("url")));
    List<Response> responses = new ArrayList<>();
    for (JsonNode saved : item.path("response")) {
      responses.add(response(saved));
    }
    // The first success answers by default; the rest, when the request asks for them.
    responses.sort((a, b) -> Boolean.compare(!success(a.status()), !success(b.status())));
    String collection =
        String.join(" / ", folders.stream().filter(name -> !name.isEmpty()).toList());
    pieces.endpoint(
        item.path("name").asString(""),
        request.isString() ? null : text(request.path("description")),
        method,
        path,
        collection,
        responses);
  }

  private static boolean success(int status) {
    return status >= 200 && status < 300;
  }

  /** A saved example as a response: its status, its Content-Type and its body. */
  private Response response(JsonNode saved) {
    int status = saved.path("code").asInt(200);
    if (status < 100 || status > 599) {
      status = 200;
    }
    String contentType = null;
    for (JsonNode header : saved.path("header")) {
      if (header.path("key").asString("").equalsIgnoreCase("Content-Type")) {
        contentType = header.path("value").asString("").strip();
      }
    }
    String body = saved.path("body").asString("");
    ImportedPieces json = new ImportedPieces(mapper, printer);
    boolean parses = json.isJson(body);
    if (contentType == null || contentType.isEmpty()) {
      contentType = parses || body.isBlank() ? ImportedPieces.JSON : "text/plain";
    }
    if (ImportedPieces.isJsonType(contentType) && !body.isBlank()) {
      // Bodies with Postman's own variables are not JSON: they come as text, as written.
      if (parses) {
        body = printer.pretty(mapper.readTree(body));
      } else {
        contentType = "text/plain";
      }
    }
    return new Response(saved.path("name").asString(""), status, contentType, body, null);
  }

  /**
   * The path of a request's URL: from its parts when it has them, else from the raw text, whose
   * host (often a variable such as {{baseUrl}}) goes.
   */
  static String path(JsonNode url) {
    if (url.isObject() && url.has("path")) {
      JsonNode parts = url.get("path");
      if (parts.isString()) {
        return "/" + parts.asString();
      }
      List<String> segments = new ArrayList<>();
      for (JsonNode part : parts) {
        segments.add(part.isString() ? part.asString() : part.path("value").asString(""));
      }
      return "/" + String.join("/", segments);
    }
    String raw = url.isString() ? url.asString() : url.path("raw").asString("");
    String rest =
        raw.strip()
            .replaceAll("^\\{\\{[^}]+}}", "")
            .replaceAll("^[a-zA-Z][a-zA-Z0-9+.-]*://[^/]*", "");
    if (!rest.startsWith("/")) {
      int slash = rest.indexOf('/');
      rest = slash < 0 ? "/" : rest.substring(slash);
    }
    return rest;
  }

  /** A description, written as text or as { content }. */
  private static @Nullable String text(JsonNode description) {
    if (description.isString()) {
      return description.asString();
    }
    String content = description.path("content").asString("");
    return content.isEmpty() ? null : content;
  }
}
