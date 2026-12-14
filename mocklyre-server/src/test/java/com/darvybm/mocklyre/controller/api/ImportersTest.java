package com.darvybm.mocklyre.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.UserRole;
import com.darvybm.mocklyre.portability.CurlImport;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** OpenAPI, Swagger, Postman and cURL imported into a project, and answering on its mock API. */
class ImportersTest extends ApiTestSupport {

  private static final String PETSTORE =
      """
      openapi: 3.0.3
      info:
        title: Tienda de mascotas
        description: La tienda de siempre
        version: 1.0.0
      paths:
        /pets:
          get:
            tags: [Mascotas]
            summary: Listar mascotas
            responses:
              '200':
                description: Una página de mascotas
                content:
                  application/json:
                    schema:
                      type: array
                      items:
                        $ref: '#/components/schemas/Pet'
          post:
            tags: [Mascotas]
            summary: Crear mascota
            responses:
              '201':
                description: Creada
                content:
                  application/json:
                    schema:
                      $ref: '#/components/schemas/Pet'
        /pets/{petId}:
          get:
            tags: [Mascotas]
            summary: Una mascota
            parameters:
              - name: petId
                in: path
                required: true
                schema: {type: integer}
            responses:
              '200':
                description: La mascota
                content:
                  application/json:
                    schema:
                      $ref: '#/components/schemas/Pet'
              '404':
                description: No existe
                content:
                  application/json:
                    example: {message: No existe}
          delete:
            tags: [Mascotas]
            responses:
              '204':
                description: Borrada
        /health:
          get:
            operationId: health
            responses:
              '200':
                description: Sano
                content:
                  application/json:
                    example: {status: UP}
          head:
            responses:
              '200': {description: Sano}
        /orders/{order-id}/items:
          get:
            responses:
              '200':
                description: Partidas
                content:
                  application/json:
                    schema:
                      type: array
                      items:
                        allOf:
                          - $ref: '#/components/schemas/Line'
                          - properties:
                              note: {type: string}
      components:
        schemas:
          Pet:
            type: object
            required: [id, name]
            properties:
              id: {type: integer}
              name: {type: string}
              tag: {type: string, enum: [perro, gato]}
          Line:
            type: object
            properties:
              sku: {type: string}
              quantity: {type: integer}
      """;

  private static final String SWAGGER =
      """
      {"swagger": "2.0", "info": {"title": "Usuarios", "version": "1"},
       "produces": ["application/json"],
       "paths": {
         "/users/{id}": {"get": {"summary": "Un usuario", "tags": ["Usuarios"],
           "responses": {"200": {"description": "OK",
             "schema": {"$ref": "#/definitions/User"}}}}}},
       "definitions": {"User": {"type": "object",
         "properties": {"id": {"type": "string", "format": "uuid"},
                        "email": {"type": "string"}}}}}
      """;

  private static final String POSTMAN =
      """
      {"info": {"name": "Tienda", "_postman_id": "1",
                "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"},
       "item": [
         {"name": "Pedidos", "item": [
           {"name": "Admin", "item": [
             {"name": "Cancelar pedido",
              "request": {"method": "POST",
                "url": {"raw": "{{baseUrl}}/orders/:id/cancel",
                        "path": ["orders", ":id", "cancel"]}},
              "response": [
                {"name": "No existe", "code": 404, "body": "{\\"error\\": \\"no\\"}",
                 "header": [{"key": "Content-Type", "value": "application/json"}]},
                {"name": "Cancelado", "code": 200, "body": "{\\"ok\\": true}",
                 "header": [{"key": "Content-Type", "value": "application/json"}]}]}]}]},
         {"name": "Salud", "request": {"method": "GET", "url": "{{baseUrl}}/ping?x=1"}}
       ]}
      """;

  private User ana;
  private String project;
  private String mock;

  @BeforeEach
  void setUp() throws Exception {
    ana = createUser("ana", UserRole.USER);
    JsonNode created =
        body(
            mockMvc.perform(json(post("/api/projects"), "{\"name\": \"Importar\"}").with(as(ana))));
    project = "/api/projects/" + created.get("id").asString();
    mock = "/m/" + created.get("publicId").asString();
  }

  private JsonNode importing(String content, boolean preview) throws Exception {
    return importing(content, preview, null);
  }

  private JsonNode importing(String content, boolean preview, String response) throws Exception {
    var request = jsonMapper.createObjectNode();
    request.put("content", content);
    request.put("preview", preview);
    request.putObject("actions");
    request.put("response", response);
    return body(
        mockMvc
            .perform(json(post(project + "/import"), request.toString()).with(as(ana)))
            .andExpect(status().isOk()));
  }

  private static List<String> refs(JsonNode response) {
    List<String> refs = new ArrayList<>();
    response.path("items").forEach(item -> refs.add(item.path("key").asString()));
    return refs;
  }

  @Test
  void openApiBecomesAResourceWithEndpointsThatReadItAndPlainEndpoints() throws Exception {
    JsonNode plan = importing(PETSTORE, true);
    assertThat(plan.path("source").asString()).isEqualTo("OPENAPI");
    assertThat(refs(plan))
        .contains(
            "resource:/pets",
            "endpoint:GET /pets",
            "endpoint:POST /pets",
            "endpoint:GET /pets/{petId}",
            "endpoint:DELETE /pets/{petId}",
            "endpoint:GET /health",
            "endpoint:GET /orders/{order_id}/items");
    assertThat(plan.path("warnings").get(0).path("code").asString()).isEqualTo("SKIPPED_OPERATION");
    assertThat(plan.path("warnings").get(0).path("item").asString()).isEqualTo("HEAD /health");

    JsonNode done = importing(PETSTORE, false);
    done.path("items").forEach(item -> assertThat(item.path("error").isNull()).isTrue());

    // The records live in the resource: what is created is there after.
    JsonNode list = body(mockMvc.perform(get(mock + "/pets")).andExpect(status().isOk()));
    assertThat(list.isArray() || list.isObject()).isTrue();
    JsonNode created =
        body(
            mockMvc
                .perform(json(post(mock + "/pets"), "{\"name\": \"Firulais\", \"tag\": \"perro\"}"))
                .andExpect(status().isCreated()));
    String id = created.path("id").asString();
    mockMvc
        .perform(get(mock + "/pets/" + id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Firulais"));
    // Another documented response, when the request asks for it.
    mockMvc
        .perform(get(mock + "/pets/" + id).header("Prefer", "code=404"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value("No existe"));
    mockMvc
        .perform(get(mock + "/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));
    // Without an example, one made from the schema, allOf joined.
    mockMvc
        .perform(get(mock + "/orders/7/items"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].sku").isString())
        .andExpect(jsonPath("$[0].quantity").isNumber())
        .andExpect(jsonPath("$[0].note").isString());

    JsonNode collections =
        body(mockMvc.perform(get(project + "/endpoint-collections").with(as(ana))));
    assertThat(collections.get(0).path("name").asString()).isEqualTo("Mascotas");
  }

  @Test
  void swaggerTwoAndAPostmanCollectionImport() throws Exception {
    JsonNode swagger = importing(SWAGGER, false);
    assertThat(swagger.path("source").asString()).isEqualTo("SWAGGER");
    mockMvc
        .perform(get(mock + "/users/abc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").isString());

    JsonNode postman = importing(POSTMAN, false);
    assertThat(postman.path("source").asString()).isEqualTo("POSTMAN");
    assertThat(refs(postman)).contains("endpoint:POST /orders/{id}/cancel", "endpoint:GET /ping");
    mockMvc
        .perform(post(mock + "/orders/9/cancel"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ok").value(true));
    mockMvc
        .perform(post(mock + "/orders/9/cancel").header("Prefer", "code=404"))
        .andExpect(status().isNotFound());
    JsonNode collections =
        body(mockMvc.perform(get(project + "/endpoint-collections").with(as(ana))));
    List<String> names = new ArrayList<>();
    collections.forEach(collection -> names.add(collection.path("name").asString()));
    assertThat(names).contains("Pedidos / Admin", "Usuarios");
  }

  @Test
  void curlAnswersTheResponsePastedOrAnEmptyObject() throws Exception {
    JsonNode plan =
        importing(
            "curl -X PATCH 'https://api.example.com/v1/users/42?full=1' \\\n"
                + "  -H 'Authorization: Bearer x' --data-raw '{\"name\":\"Ana\"}'",
            true);
    assertThat(plan.path("source").asString()).isEqualTo("CURL");
    assertThat(refs(plan)).containsExactly("endpoint:PATCH /v1/users/42");

    importing("curl https://api.example.com/v1/me", false, "{\"name\": \"Ana\"}");
    mockMvc
        .perform(get(mock + "/v1/me"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Ana"));
    importing("curl -d 'a=1' api.example.com/forms", false);
    mockMvc.perform(post(mock + "/forms")).andExpect(status().isOk());
  }

  @Test
  void curlCommandsAreSplitAsAShellWould() {
    var commands =
        CurlImport.commands(
            "$ curl \"https://x.io/a b\" -H \"X: \\\"y\\\"\"\ncurl --request DELETE x.io/c\n");
    assertThat(commands).hasSize(2);
    assertThat(CurlImport.parse(commands.get(0)).path()).isEqualTo("/a b");
    assertThat(CurlImport.parse(commands.get(1)).method()).isEqualTo("DELETE");
  }
}
