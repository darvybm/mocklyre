import { z } from "zod";

import {
  authDraftOf,
  authDraftSchema,
  checkCustomAuth,
  savedAuthSchema,
  toAuthRequest,
} from "@/features/auth-scheme/auth-scheme";
import type { Schemas } from "@/lib/api/client";

import { HTTP_METHODS } from "../api";
import { isValidPathTemplate } from "../endpoint-schema";
import { withoutVariables } from "./template-variables";

export type EndpointDetail = Schemas["EndpointDetailResponse"];
type RuleSource = Schemas["ResponseRuleDto"]["source"];
type RuleOperator = Schemas["ResponseRuleDto"]["operator"];

export const RULE_SOURCES: readonly RuleSource[] = ["HEADER", "QUERY", "PATH_PARAM", "BODY"];
export const RULE_OPERATORS: readonly RuleOperator[] = [
  "EQUALS",
  "NOT_EQUALS",
  "CONTAINS",
  "REGEX",
  "EXISTS",
  "NOT_EXISTS",
];
export const operatorNeedsValue = (operator: RuleOperator) =>
  operator !== "EXISTS" && operator !== "NOT_EXISTS";

/** Same limits as the server's EndpointRequest, ResponseRequest and RuleRequest. */
export const LIMITS = {
  name: 100,
  description: 1000,
  collection: 100,
  path: 255,
  responses: 20,
  rules: 20,
  headers: 50,
  body: 60_000,
  delay: 10_000,
} as const;

/** JSON path subset the server accepts for body rules: $, $.user.email, $.items[0].id. */
const JSON_PATH = /^\$(\.[A-Za-z_][A-Za-z0-9_-]*|\[\d+\])*$/;

export type SourceAction = Schemas["SourceAction"];

/** What a response that reads a resource does, in the order they are offered. */
export const SOURCE_ACTIONS: readonly SourceAction[] = [
  "LIST",
  "GET",
  "CREATE",
  "UPDATE",
  "DELETE",
];

/** Actions on one record, found by the key the response gives. */
export const onRecord = (action: SourceAction) =>
  action === "GET" || action === "UPDATE" || action === "DELETE";

/** Actions that save values: the request's body or the response's own. */
export const saves = (action: SourceAction) => action === "CREATE" || action === "UPDATE";

/**
 * The action a route most likely means, from its method and its parameters: GET /orders lists,
 * GET /orders/{id} reads one, POST /orders creates, POST /orders/{id}/pay or PUT and PATCH
 * change one, DELETE deletes. Only where a response starts reading a resource; the user can
 * change it.
 */
export function actionFor(method: string, path: string): SourceAction {
  const trimmed = path.trim();
  const endsOnOne = /\{[^/}]+\}\/?$/.test(trimmed);
  switch (method) {
    case "GET":
      return endsOnOne ? "GET" : "LIST";
    case "POST":
      return trimmed.includes("{") ? "UPDATE" : "CREATE";
    case "PUT":
    case "PATCH":
      return "UPDATE";
    case "DELETE":
      return "DELETE";
    default:
      return "LIST";
  }
}

/** The status each action answers with when it goes well. */
export const SOURCE_STATUS: Record<SourceAction, number> = {
  LIST: 200,
  GET: 200,
  CREATE: 201,
  UPDATE: 200,
  DELETE: 204,
};

/** Whether a template reads as JSON once its variables are values. */
const templateIsJson = (text: string) => {
  try {
    JSON.parse(withoutVariables(text));
    return true;
  } catch {
    return false;
  }
};

const isJsonContentType = (contentType: string) => /[/+]json(\s*;|$)/i.test(contentType.trim());

const isValidJson = (text: string) => {
  try {
    JSON.parse(text);
    return true;
  } catch {
    return false;
  }
};

const compiles = (pattern: string) => {
  try {
    return new RegExp(pattern) instanceof RegExp;
  } catch {
    return false;
  }
};

const ruleSchema = z
  .object({
    source: z.enum(RULE_SOURCES),
    key: z.string().trim().min(1, "errors.required").max(200, "errors.maxLength"),
    operator: z.enum(RULE_OPERATORS),
    value: z.string().max(1000, "errors.maxLength"),
  })
  .superRefine((rule, context) => {
    if (operatorNeedsValue(rule.operator) && rule.value === "") {
      context.addIssue({ code: "custom", path: ["value"], message: "errors.required" });
    }
    if (rule.operator === "REGEX" && rule.value !== "" && !compiles(rule.value)) {
      context.addIssue({ code: "custom", path: ["value"], message: "editor.errors.regex" });
    }
    if (rule.source === "BODY" && !JSON_PATH.test(rule.key)) {
      context.addIssue({ code: "custom", path: ["key"], message: "editor.errors.jsonPath" });
    }
  });

/**
 * Where a response takes its data, as the editor keeps it: off for its body as it is, or a
 * resource and what to do with its records. The shape is the body the answer gets, kept apart from
 * the fixed body so switching back and forth loses neither.
 */
const sourceSchema = z.object({
  enabled: z.boolean(),
  resourcePath: z.string(),
  action: z.enum(SOURCE_ACTIONS),
  key: z.string().max(255, "errors.maxLength"),
  filters: z
    .array(z.object({ field: z.string(), value: z.string().max(255, "errors.maxLength") }))
    .max(10),
  fields: z.array(z.string()).max(50),
  changesMode: z.enum(["request", "custom"]),
  changes: z.string().max(10_000, "errors.maxLength"),
  shapeMode: z.enum(["resource", "custom"]),
  shape: z.string().max(LIMITS.body, "errors.maxLength"),
});

export type SourceFormValues = z.infer<typeof sourceSchema>;

export function emptySource(): SourceFormValues {
  return {
    enabled: false,
    resourcePath: "",
    action: "LIST",
    key: "",
    filters: [],
    fields: [],
    changesMode: "request",
    changes: "{}",
    shapeMode: "resource",
    shape: "",
  };
}

const responseSchema = z
  .object({
    /** Client-side id, so lists keep their identity while reordering. */
    uid: z.string(),
    name: z.string().trim().min(1, "errors.required").max(LIMITS.name, "errors.maxLength"),
    defaultResponse: z.boolean(),
    matchMode: z.enum(["ALL", "ANY"]),
    statusCode: z.number().int().min(100).max(599),
    contentType: z.string().trim().min(1, "errors.required").max(100, "errors.maxLength"),
    headers: z.array(z.object({ name: z.string().trim(), value: z.string() })).max(LIMITS.headers),
    body: z.string().max(LIMITS.body, "errors.maxLength"),
    templated: z.boolean(),
    delayMinMs: z.number().int().min(0).max(LIMITS.delay),
    delayMaxMs: z.number().int().min(0).max(LIMITS.delay),
    failureRate: z.number().int().min(0).max(100),
    failureStatusCode: z.number().int().min(100).max(599),
    rules: z.array(ruleSchema).max(LIMITS.rules),
    source: sourceSchema,
  })
  .superRefine((response, context) => {
    if (response.delayMinMs > response.delayMaxMs) {
      context.addIssue({ code: "custom", path: ["delayMinMs"], message: "editor.errors.delay" });
    }
    const { source } = response;
    if (source.enabled) {
      if (source.resourcePath === "") {
        context.addIssue({
          code: "custom",
          path: ["source", "resourcePath"],
          message: "editor.errors.sourceResource",
        });
      }
      if (onRecord(source.action) && source.key.trim() === "") {
        context.addIssue({ code: "custom", path: ["source", "key"], message: "errors.required" });
      }
      if (source.action === "LIST") {
        source.filters.forEach((filter, at) => {
          if (filter.field === "") {
            context.addIssue({
              code: "custom",
              path: ["source", "filters", at, "field"],
              message: "errors.required",
            });
          }
        });
      }
      if (saves(source.action) && source.changesMode === "custom") {
        if (!templateIsJson(source.changes)) {
          context.addIssue({
            code: "custom",
            path: ["source", "changes"],
            message: "editor.errors.json",
          });
        }
      }
      if (
        source.shapeMode === "custom" &&
        source.shape.trim() !== "" &&
        isJsonContentType(response.contentType) &&
        !templateIsJson(source.shape)
      ) {
        context.addIssue({
          code: "custom",
          path: ["source", "shape"],
          message: "editor.errors.json",
        });
      }
    }
    if (
      !source.enabled &&
      response.body.trim() !== "" &&
      !response.templated &&
      isJsonContentType(response.contentType) &&
      !isValidJson(response.body)
    ) {
      context.addIssue({ code: "custom", path: ["body"], message: "editor.errors.json" });
    }
    if (!response.defaultResponse && response.rules.length === 0) {
      context.addIssue({ code: "custom", path: ["rules"], message: "editor.errors.noRules" });
    }
  });

export const AUTH_MODES = ["INHERIT", "NONE", "CUSTOM"] as const;

/** HMAC hashes and encodings a signature check takes. */
export const HMAC_ALGORITHMS = ["SHA256", "SHA1", "SHA512"] as const;
export const SIGNATURE_ENCODINGS = ["HEX", "BASE64"] as const;

/**
 * What the endpoint checks before answering. Each check keeps its draft while it is off, so
 * turning it on again brings back what was written.
 */
const checksSchema = z.object({
  signatureOn: z.boolean(),
  header: z.string().trim().max(100, "errors.maxLength"),
  secret: z.string().max(500, "errors.maxLength"),
  algorithm: z.enum(HMAC_ALGORITHMS),
  encoding: z.enum(SIGNATURE_ENCODINGS),
  prefix: z.string().max(40, "errors.maxLength"),
  failFirstOn: z.boolean(),
  times: z.number().int().min(1).max(1000),
  status: z.number().int().min(400).max(599),
});

function checkChecks(values: { checks: z.infer<typeof checksSchema> }, ctx: z.RefinementCtx) {
  const { checks } = values;
  if (!checks.signatureOn) return;
  if (!checks.header) {
    ctx.addIssue({ code: "custom", path: ["checks", "header"], message: "errors.required" });
  } else if (!/^[!#$%&'*+.^_`|~0-9A-Za-z-]+$/.test(checks.header)) {
    ctx.addIssue({
      code: "custom",
      path: ["checks", "header"],
      message: "editor.checks.badHeader",
    });
  }
  if (!checks.secret.trim()) {
    ctx.addIssue({ code: "custom", path: ["checks", "secret"], message: "errors.required" });
  }
}

export const endpointFormSchema = z
  .object({
    method: z.enum(HTTP_METHODS),
    pathTemplate: z
      .string()
      .trim()
      .min(1, "errors.required")
      .max(LIMITS.path, "errors.maxLength")
      .refine(isValidPathTemplate, "endpoints.create.invalidPath"),
    name: z.string().trim().min(1, "errors.required").max(LIMITS.name, "errors.maxLength"),
    description: z.string().max(LIMITS.description, "errors.maxLength"),
    /** Collection that groups it in the list; empty for none. */
    collection: z.string().max(LIMITS.collection, "errors.maxLength"),
    enabled: z.boolean(),
    authMode: z.enum(AUTH_MODES),
    /** The endpoint's own scheme and credentials, used when the mode is "CUSTOM". */
    auth: authDraftSchema,
    /** What the server keeps of it, so an empty secret means "keep the stored one". */
    authSaved: savedAuthSchema,
    /** ISO date-time, or "" for no expiry. */
    expiresAt: z.string(),
    responses: z.array(responseSchema).min(1).max(LIMITS.responses),
    checks: checksSchema,
    /** Sent by tests to its control endpoints; empty until the endpoint is saved. */
    controlKey: z.string(),
  })
  .superRefine(checkCustomAuth)
  .superRefine(checkChecks);

export type EndpointFormValues = z.infer<typeof endpointFormSchema>;
export type ResponseFormValues = EndpointFormValues["responses"][number];
export type RuleFormValues = ResponseFormValues["rules"][number];

export const newUid = () => crypto.randomUUID();

export function newResponse(isDefault: boolean, statusCode = 200): ResponseFormValues {
  return {
    uid: newUid(),
    name: "",
    defaultResponse: isDefault,
    matchMode: "ALL",
    statusCode,
    contentType: "application/json",
    headers: [],
    body: "{}",
    templated: false,
    delayMinMs: 0,
    delayMaxMs: 0,
    failureRate: 0,
    failureStatusCode: 503,
    rules: [],
    source: emptySource(),
  };
}

export function newRule(): RuleFormValues {
  return { source: "HEADER", key: "", operator: "EQUALS", value: "" };
}

/** A blank endpoint: GET with one default 200 response. */
export function emptyEndpoint(defaultResponseName: string): EndpointFormValues {
  return {
    method: "GET",
    pathTemplate: "/",
    name: "",
    description: "",
    collection: "",
    enabled: true,
    authMode: "INHERIT",
    auth: authDraftOf(null, "API_KEY"),
    authSaved: null,
    expiresAt: "",
    responses: [{ ...newResponse(true), name: defaultResponseName }],
    checks: checksOf(null),
    controlKey: "",
  };
}

/** The form's draft of the checks a saved endpoint has, with defaults for those it has not. */
export function checksOf(checks: Schemas["EndpointChecks"] | null): EndpointFormValues["checks"] {
  const signature = checks?.signature;
  const failFirst = checks?.failFirst;
  return {
    signatureOn: !!signature,
    header: signature?.header ?? "X-Signature",
    secret: signature?.secret ?? "",
    algorithm: signature?.algorithm ?? "SHA256",
    encoding: signature?.encoding ?? "HEX",
    prefix: signature?.prefix ?? "",
    failFirstOn: !!failFirst,
    times: failFirst?.times ?? 2,
    status: failFirst?.status ?? 503,
  };
}

function toChecksRequest(checks: EndpointFormValues["checks"]): Schemas["EndpointChecks"] | null {
  if (!checks.signatureOn && !checks.failFirstOn) return null;
  return {
    signature: checks.signatureOn
      ? {
          header: checks.header,
          secret: checks.secret,
          algorithm: checks.algorithm,
          encoding: checks.encoding,
          prefix: checks.prefix.trim() || null,
        }
      : null,
    failFirst: checks.failFirstOn ? { times: checks.times, status: checks.status } : null,
  };
}

/** A saved response's fixed body and source: with a source, its body is the answer's shape. */
function bodyAndSourceOf(
  response: Schemas["EndpointResponseDto"],
): Pick<ResponseFormValues, "body" | "source"> {
  const source = response.source;
  if (!source) return { body: response.body ?? "", source: emptySource() };
  const shape = response.body ?? "";
  return {
    body: "{}",
    source: {
      enabled: true,
      resourcePath: source.resourcePath,
      action: source.action,
      key: source.key ?? "",
      filters: (source.filters ?? []).map(({ field, value }) => ({ field, value })),
      fields: source.fields ?? [],
      changesMode: source.changes ? "custom" : "request",
      changes: source.changes ?? "{}",
      shapeMode: shape.trim() ? "custom" : "resource",
      shape,
    },
  };
}

/** The source of a response as the API takes it; null when it answers its body as it is. */
function toSourceRequest(source: SourceFormValues): Schemas["ResponseSource"] | null {
  if (!source.enabled) return null;
  return {
    resourcePath: source.resourcePath,
    action: source.action,
    ...(onRecord(source.action) && { key: source.key.trim() }),
    ...(source.action === "LIST" &&
      source.filters.length > 0 && {
        filters: source.filters.map(({ field, value }) => ({ field, value })),
      }),
    ...(source.fields.length > 0 && { fields: source.fields }),
    ...(saves(source.action) && source.changesMode === "custom" && { changes: source.changes }),
  };
}

/** Form values from a saved endpoint: the default response first, the rest by priority. */
export function fromDetail(detail: EndpointDetail): EndpointFormValues {
  const responses = detail.responses
    .toSorted((a, b) =>
      a.defaultResponse === b.defaultResponse
        ? a.priority - b.priority
        : a.defaultResponse
          ? -1
          : 1,
    )
    .map((response): ResponseFormValues => {
      const { body, source } = bodyAndSourceOf(response);
      return {
        body,
        source,
        uid: response.id,
        name: response.name,
        defaultResponse: response.defaultResponse,
        matchMode: response.matchMode,
        statusCode: response.statusCode,
        contentType: response.contentType,
        headers: Object.entries(response.headers).map(([name, value]) => ({ name, value })),
        templated: response.templated,
        delayMinMs: response.delayMinMs,
        delayMaxMs: response.delayMaxMs,
        failureRate: response.failureRate,
        failureStatusCode: response.failureStatusCode,
        rules: response.rules.map((rule) => ({
          source: rule.source,
          key: rule.key,
          operator: rule.operator,
          value: rule.value ?? "",
        })),
      };
    });
  return {
    method: detail.method,
    pathTemplate: detail.pathTemplate,
    name: detail.name,
    description: detail.description ?? "",
    collection: detail.collection ?? "",
    enabled: detail.enabled,
    authMode: detail.authMode,
    auth: authDraftOf(detail.auth, detail.auth?.type ?? "API_KEY"),
    authSaved: detail.auth ?? null,
    expiresAt: detail.expiresAt ?? "",
    responses,
    checks: checksOf(detail.checks),
    controlKey: detail.controlKey,
  };
}

/** The body the API gets: the fixed one, or with a source the shape of the answer, if any. */
function bodyRequestOf(
  response: ResponseFormValues,
): Pick<Schemas["ResponseRequest"], "body" | "templated" | "source"> {
  const source = toSourceRequest(response.source);
  if (source) {
    const shape = response.source.shapeMode === "custom" ? response.source.shape.trim() : "";
    return { ...(shape && { body: response.source.shape }), templated: false, source };
  }
  return { ...(response.body !== "" && { body: response.body }), templated: response.templated };
}

/** The API request: priorities follow the order of the conditional responses. */
export function toRequest(values: EndpointFormValues): Schemas["EndpointRequest"] {
  let priority = 0;
  return {
    name: values.name,
    method: values.method,
    pathTemplate: values.pathTemplate,
    enabled: values.enabled,
    authMode: values.authMode,
    ...(values.authMode === "CUSTOM" && { auth: toAuthRequest(values.auth) }),
    ...(values.description.trim() && { description: values.description.trim() }),
    collection: values.collection.trim() || null,
    checks: toChecksRequest(values.checks),
    ...(values.expiresAt && { expiresAt: values.expiresAt }),
    responses: values.responses.map((response) => {
      if (!response.defaultResponse) {
        priority += 1;
      }
      return {
        name: response.name,
        defaultResponse: response.defaultResponse,
        priority: response.defaultResponse ? 0 : priority,
        matchMode: response.matchMode,
        statusCode: response.statusCode,
        contentType: response.contentType,
        headers: Object.fromEntries(
          response.headers
            .filter((header) => header.name !== "")
            .map((header) => [header.name, header.value]),
        ),
        ...bodyRequestOf(response),
        delayMinMs: response.delayMinMs,
        delayMaxMs: response.delayMaxMs,
        failureRate: response.failureRate,
        failureStatusCode: response.failureStatusCode,
        rules: response.defaultResponse
          ? []
          : response.rules.map((rule) => ({
              source: rule.source,
              key: rule.key,
              operator: rule.operator,
              ...(operatorNeedsValue(rule.operator) && { value: rule.value }),
            })),
      };
    }),
  };
}

/** Parameter names in a path template: "/pokemon/{id}/moves/{moveId}" gives ["id", "moveId"]. */
export function pathParams(path: string): string[] {
  return [...path.matchAll(/\{([A-Za-z][A-Za-z0-9_]*)\}/g)].flatMap((match) =>
    match[1] ? [match[1]] : [],
  );
}

/** A server field path ("responses[0].rules[1].value") as a form path ("responses.0.rules.1.value"). */
export const formPathOf = (field: string) => field.replaceAll(/\[(\d+)\]/g, ".$1");

/**
 * Conditional responses that can never answer: one placed after another with exactly the same
 * conditions (the earlier one always wins). Returns their indexes in `responses`.
 */
export function unreachableResponses(responses: ResponseFormValues[]): Map<number, number> {
  const seen = new Map<string, number>();
  const unreachable = new Map<number, number>();
  responses.forEach((response, index) => {
    if (response.defaultResponse || response.rules.length === 0) {
      return;
    }
    const signature = `${response.matchMode}|${response.rules
      .map((rule) => `${rule.source}:${rule.key}:${rule.operator}:${rule.value}`)
      .toSorted()
      .join("&")}`;
    const earlier = seen.get(signature);
    if (earlier === undefined) {
      seen.set(signature, index);
    } else {
      unreachable.set(index, earlier);
    }
  });
  return unreachable;
}
