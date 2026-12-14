import { FIXED, ONE_OF } from "@/features/resources/generators";
import type { ResourceField } from "@/features/resources/resource-fields";
import type { Schemas } from "@/lib/api/client";

/*
 * AsyncAPI, the standard that describes event APIs as OpenAPI describes HTTP ones: a project's
 * streams become channels whose messages carry a JSON Schema made from the stream's fields. The
 * server reads these documents back when importing.
 */

type JsonSchema = Record<string, unknown>;

/** What a stream needs to be described as a channel. */
export interface AsyncStream {
  name: string;
  path: string;
  channel: Schemas["StreamChannel"];
  fields: ResourceField[];
  sample: Record<string, unknown>;
  eventsPerMinute: number;
}

/** Where the project's streams are served, as AsyncAPI servers say it. */
export interface AsyncServer {
  /** "localhost:5173" */
  host: string;
  /** "/m/n2o9uur3" */
  pathname: string;
  secure: boolean;
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  value !== null && typeof value === "object" && !Array.isArray(value);

/** A channel's key: the path without slashes, such as "humedad" or "pedidos-tienda". */
const channelKey = (path: string) =>
  path.replaceAll(/^\/+|\/+$/g, "").replaceAll(/[^A-Za-z0-9]+/g, "-") || "root";

const camel = (key: string) =>
  key.replaceAll(/-(\w)/g, (_, letter: string) => letter.toUpperCase());

/** A field as JSON Schema: its type, and the values it can take when they are known. */
export function schemaOfField(field: ResourceField): JsonSchema {
  if (field.generator === FIXED) return { const: field.value ?? null };
  if (field.generator === ONE_OF && field.args.length > 0) {
    return { type: field.type === "STRING" ? "string" : "number", enum: field.args };
  }
  switch (field.type) {
    case "INTEGER":
      return { type: "integer" };
    case "NUMBER":
      return { type: "number" };
    case "BOOLEAN":
      return { type: "boolean" };
    case "DATE":
      return { type: "string", format: "date-time" };
    case "UUID":
      return { type: "string", format: "uuid" };
    case "OBJECT":
      return objectSchema(field.fields ?? []);
    case "ARRAY": {
      const [min, max] = field.args;
      return {
        type: "array",
        items: field.items ? schemaOfField(field.items) : {},
        ...(typeof min === "number" ? { minItems: min } : {}),
        ...(typeof max === "number" ? { maxItems: max } : {}),
      };
    }
    default:
      return { type: "string" };
  }
}

/** Fields as the schema of an object, with the required ones listed. */
export function objectSchema(fields: ResourceField[]): JsonSchema {
  const required = fields.filter((field) => field.required).map((field) => field.name);
  return {
    type: "object",
    properties: Object.fromEntries(fields.map((field) => [field.name, schemaOfField(field)])),
    ...(required.length > 0 ? { required } : {}),
  };
}

/** The schema of an example value, for streams whose fields are not their own (a resource's). */
function schemaOfValue(value: unknown): JsonSchema {
  if (typeof value === "boolean") return { type: "boolean" };
  if (typeof value === "number") return { type: Number.isInteger(value) ? "integer" : "number" };
  if (Array.isArray(value))
    return { type: "array", items: value.length ? schemaOfValue(value[0]) : {} };
  if (isRecord(value)) {
    return {
      type: "object",
      properties: Object.fromEntries(
        Object.entries(value).map(([key, v]) => [key, schemaOfValue(v)]),
      ),
    };
  }
  return { type: "string" };
}

/** An AsyncAPI 3.0 document of the given streams, served from the project's mock URL. */
export function toAsyncApi(
  project: { name: string; description: string | null },
  server: AsyncServer,
  streams: AsyncStream[],
): JsonSchema {
  const protocols = new Set(streams.map((stream) => stream.channel));
  const servers: JsonSchema = {};
  if (protocols.has("SSE")) {
    servers.sse = {
      host: server.host,
      pathname: server.pathname,
      protocol: server.secure ? "https" : "http",
      description: "Server-Sent Events",
    };
  }
  if (protocols.has("WEBSOCKET")) {
    servers.websocket = {
      host: server.host,
      pathname: server.pathname,
      protocol: server.secure ? "wss" : "ws",
      description: "WebSocket",
    };
  }
  const channels: JsonSchema = {};
  const operations: JsonSchema = {};
  for (const stream of streams) {
    const key = channelKey(stream.path);
    const serverKey = stream.channel === "SSE" ? "sse" : "websocket";
    channels[key] = {
      address: stream.path,
      title: stream.name,
      servers: [{ $ref: `#/servers/${serverKey}` }],
      messages: {
        event: {
          name: "event",
          contentType: "application/json",
          payload:
            stream.fields.length > 0 ? objectSchema(stream.fields) : schemaOfValue(stream.sample),
          examples: [{ payload: stream.sample }],
        },
      },
      "x-mocklyre-events-per-minute": stream.eventsPerMinute,
    };
    operations[camel(`receive-${key}`)] = {
      action: "receive",
      channel: { $ref: `#/channels/${key}` },
      messages: [{ $ref: `#/channels/${key}/messages/event` }],
    };
  }
  return {
    asyncapi: "3.0.0",
    info: {
      title: project.name,
      version: "1.0.0",
      ...(project.description ? { description: project.description } : {}),
    },
    defaultContentType: "application/json",
    servers,
    channels,
    operations,
  };
}
