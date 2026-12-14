import { describe, expect, it } from "vitest";

import { newField } from "@/features/resources/resource-fields";

import { toAsyncApi } from "./asyncapi";

const server = { host: "localhost:5173", pathname: "/m/abc", secure: false };

describe("AsyncAPI", () => {
  it("describes a stream as a 3.0 channel with a schema of its fields", () => {
    const document = toAsyncApi({ name: "Tienda", description: null }, server, [
      {
        name: "Pedidos",
        path: "/pedidos",
        channel: "WEBSOCKET",
        eventsPerMinute: 120,
        sample: { id: "1", status: "pagado" },
        fields: [
          newField({ name: "id", type: "UUID" }),
          newField({ name: "status", generator: "oneOf", args: ["nuevo", "pagado"] }),
          newField({ name: "total", type: "NUMBER", required: false }),
        ],
      },
    ]);
    expect(document.asyncapi).toBe("3.0.0");
    expect(document.servers).toEqual({
      websocket: expect.objectContaining({ protocol: "ws", host: "localhost:5173" }),
    });
    expect(document.channels).toMatchObject({
      pedidos: {
        address: "/pedidos",
        messages: {
          event: {
            payload: {
              type: "object",
              required: ["id", "status"],
              properties: {
                id: { type: "string", format: "uuid" },
                status: { type: "string", enum: ["nuevo", "pagado"] },
                total: { type: "number" },
              },
            },
          },
        },
      },
    });
  });
});
