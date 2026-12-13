import { describe, expect, it } from "vitest";

import {
  actionFor,
  emptyEndpoint,
  emptySource,
  endpointFormSchema,
  fromDetail,
  newResponse,
  toRequest,
  type EndpointDetail,
  type EndpointFormValues,
  type SourceFormValues,
} from "./endpoint-form";

const withSource = (source: Partial<SourceFormValues>): EndpointFormValues => ({
  ...emptyEndpoint("OK"),
  name: "Mi usuario",
  pathTemplate: "/users/{id}",
  responses: [
    {
      ...newResponse(true),
      name: "OK",
      source: { ...emptySource(), enabled: true, resourcePath: "/users", ...source },
    },
  ],
});

describe("responses that read a resource", () => {
  it("sends the source and the shape instead of the fixed body", () => {
    const request = toRequest(
      withSource({
        action: "GET",
        key: "{{request.path.id}}",
        fields: ["name"],
        shapeMode: "custom",
        shape: '{"user": {{item}}}',
        // Kept on screen, but only lists use them.
        filters: [{ field: "role", value: "admin" }],
      }),
    );
    const response = request.responses[0];
    expect(response?.body).toBe('{"user": {{item}}}');
    expect(response?.templated).toBe(false);
    expect(response?.source).toEqual({
      resourcePath: "/users",
      action: "GET",
      key: "{{request.path.id}}",
      fields: ["name"],
    });
  });

  it("leaves the body out when the answer looks like the resource", () => {
    const response = toRequest(withSource({ action: "LIST" })).responses[0];
    expect(response?.body).toBeUndefined();
    expect(response?.source).toEqual({ resourcePath: "/users", action: "LIST" });
  });

  it("sends custom values only for the actions that save", () => {
    const update = toRequest(
      withSource({
        action: "UPDATE",
        key: "1",
        changesMode: "custom",
        changes: '{"status": "cancelled"}',
      }),
    ).responses[0];
    expect(update?.source?.changes).toBe('{"status": "cancelled"}');
  });

  it("asks for the resource, the record and valid JSON", () => {
    const result = endpointFormSchema.safeParse(
      withSource({
        resourcePath: "",
        action: "UPDATE",
        key: " ",
        changesMode: "custom",
        changes: "{nope",
      }),
    );
    expect(result.success).toBe(false);
    const paths = result.error?.issues.map((issue) => issue.path.join("."));
    expect(paths).toEqual(
      expect.arrayContaining([
        "responses.0.source.resourcePath",
        "responses.0.source.key",
        "responses.0.source.changes",
      ]),
    );
  });

  it("reads a saved source back, keeping a fixed body to switch to", () => {
    const detail = {
      id: "e1",
      projectId: "p1",
      name: "Lista",
      description: null,
      method: "GET",
      pathTemplate: "/v2/users",
      enabled: true,
      expiresAt: null,
      authMode: "INHERIT",
      responses: [
        {
          id: "r1",
          name: "OK",
          defaultResponse: true,
          priority: 0,
          matchMode: "ALL",
          statusCode: 200,
          contentType: "application/json",
          headers: {},
          body: '{"results": {{items}}}',
          templated: false,
          delayMinMs: 0,
          delayMaxMs: 0,
          failureRate: 0,
          failureStatusCode: 503,
          rules: [],
          source: {
            resourcePath: "/users",
            action: "LIST",
            filters: [{ field: "role", value: "admin" }],
          },
        },
      ],
      collection: null,
      checks: null,
      controlKey: "ck_test",
      createdAt: "2026-12-13T00:00:00Z",
      updatedAt: "2026-12-13T00:00:00Z",
    } satisfies EndpointDetail;
    const response = fromDetail(detail).responses[0];
    expect(response?.body).toBe("{}");
    expect(response?.source).toMatchObject({
      enabled: true,
      action: "LIST",
      filters: [{ field: "role", value: "admin" }],
      shapeMode: "custom",
      shape: '{"results": {{items}}}',
      changesMode: "request",
    });
  });
});

describe("the action a route most likely means", () => {
  it("follows the method and whether the route ends in a parameter", () => {
    expect(actionFor("GET", "/orders")).toBe("LIST");
    expect(actionFor("GET", "/orders/{id}")).toBe("GET");
    expect(actionFor("POST", "/orders")).toBe("CREATE");
    expect(actionFor("POST", "/orders/{id}")).toBe("UPDATE");
    expect(actionFor("POST", "/orders/{id}/pay")).toBe("UPDATE");
    expect(actionFor("PATCH", "/orders/{id}")).toBe("UPDATE");
    expect(actionFor("DELETE", "/orders/{id}")).toBe("DELETE");
  });
});
