import { http, HttpResponse } from "msw";

import { FIXED, GENERATOR_BY_KEY, ONE_OF } from "@/features/resources/generators";
import {
  ALL_OPERATIONS,
  BASE_PATH,
  childrenOf,
  depthOf,
  FIELD_TYPES,
  MAX_DEPTH,
  type ResourceField,
} from "@/features/resources/resource-fields";
import {
  DEFAULT_FAILURE_STATUS,
  DEFAULT_MAX_PAGE_SIZE,
  DEFAULT_PAGE_SIZE,
  MAX_DELAY_MS,
  MAX_PAGE_SIZE,
  idCandidates,
} from "@/features/resources/resource-settings";
import type { Schemas } from "@/lib/api/client";

import { db } from "../db";
import {
  conflict,
  newId,
  noContent,
  notFound,
  nowIso,
  readJson,
  sessionUser,
  unauthorized,
  Validator,
} from "../http";
import { generateRecords, type IdsOf } from "../resource-data";
import { currentScenario } from "../scenarios";
import type { StoredResource } from "../types";
import { ownedProject } from "./projects";
import { MAX_RECORDS } from "./resource-records";

type ResourceRequest = Partial<Schemas["ResourceRequest"]>;

/** Records a new resource starts with when no example brings its own. */
const GENERATED_RECORDS = 20;
const MAX_FIELDS = 50;

const between = (value: unknown, min: number, max: number) =>
  typeof value === "number" && Number.isInteger(value) && value >= min && value <= max;

function context(projectId: string | readonly string[] | undefined) {
  const user = sessionUser();
  if (!user) return unauthorized();
  return ownedProject(user, projectId) ?? notFound("Project");
}

/** Every field, nested ones included. */
const allFields = (fields: ResourceField[]): ResourceField[] =>
  fields.flatMap((field) => [field, ...allFields(childrenOf(field) ?? [])]);

const knownGenerator = (field: ResourceField) =>
  field.generator === null ||
  field.generator === FIXED ||
  field.generator === ONE_OF ||
  GENERATOR_BY_KEY.has(field.generator);

/** Ids of the project's resource at a base path, for fields that point to it. */
export const idsIn =
  (projectId: string): IdsOf =>
  (path) => {
    const target = db.state.resources.find(
      (candidate) => candidate.projectId === projectId && candidate.basePath === path,
    );
    return target ? target.records.map((record) => record[target.idField]) : [];
  };

/** The endpoints whose responses read a resource, as "GET /users/me". */
const readersOf = (resource: StoredResource) =>
  db.state.endpoints
    .filter(
      (endpoint) =>
        endpoint.projectId === resource.projectId &&
        endpoint.responses.some((response) => response.source?.resourcePath === resource.basePath),
    )
    .map((endpoint) => `${endpoint.method} ${endpoint.pathTemplate}`)
    .toSorted();

const toDetail = ({ records: _records, ...resource }: StoredResource) => ({
  ...resource,
  readBy: readersOf({ ...resource, records: [] }),
  recordLimit: MAX_RECORDS,
});

/** Base paths of the resources this one points to or that point to it, in the same project. */
function relatedPaths(resource: StoredResource) {
  const siblings = db.state.resources.filter(
    (candidate) => candidate.projectId === resource.projectId && candidate !== resource,
  );
  const outgoing = allFields(resource.fields).flatMap((field) =>
    field.references ? [field.references] : [],
  );
  const incoming = siblings
    .filter((sibling) =>
      allFields(sibling.fields).some((field) => field.references === resource.basePath),
    )
    .map((sibling) => sibling.basePath);
  return [...new Set([...outgoing, ...incoming])].filter((path) =>
    siblings.some((sibling) => sibling.basePath === path),
  );
}

const toSummary = (resource: StoredResource): Schemas["ResourceSummaryResponse"] => ({
  id: resource.id,
  name: resource.name,
  icon: resource.icon,
  basePath: resource.basePath,
  operations: resource.operations,
  readBy: readersOf(resource),
  fieldCount: resource.fields.length,
  recordCount: resource.records.length,
  relatedPaths: relatedPaths(resource),
  updatedAt: resource.updatedAt,
});

function validate(body: ResourceRequest) {
  const fields = body.fields ?? [];
  const names = fields.map((field) => field.name);
  return new Validator()
    .required("name", body.name)
    .maxLength("name", body.name, 100)
    .required("basePath", body.basePath)
    .maxLength("basePath", body.basePath, 255)
    .check(
      "basePath",
      !body.basePath || BASE_PATH.test(body.basePath),
      "must start with '/' and have no parameters, such as /pokemon",
    )
    .check(
      "fields",
      fields.length > 0 && fields.length <= MAX_FIELDS,
      `size must be between 1 and ${MAX_FIELDS}`,
    )
    .check(
      "operations",
      (body.operations ?? []).every((operation) => ALL_OPERATIONS.includes(operation)),
      "only known operations",
    )
    .check("fields", new Set(names).size === names.length, "field names must be unique")
    .check(
      "fields",
      fields.every((field) => field.name.trim() !== "" && FIELD_TYPES.includes(field.type)),
      "every field needs a name and a known type",
    )
    .check("fields", depthOf(fields) <= MAX_DEPTH, `at most ${MAX_DEPTH} levels of fields`)
    .check("fields", allFields(fields).every(knownGenerator), "every generator must be a known one")
    .check(
      "idField",
      body.idField === undefined ||
        idCandidates(fields).some((field) => field.name === body.idField),
      "must be a top-level INTEGER, UUID or STRING field",
    )
    .check(
      "maxPageSize",
      body.maxPageSize === undefined || between(body.maxPageSize, 1, MAX_PAGE_SIZE),
      `must be between 1 and ${MAX_PAGE_SIZE}`,
    )
    .check(
      "defaultPageSize",
      body.defaultPageSize === undefined ||
        between(body.defaultPageSize, 1, body.maxPageSize ?? MAX_PAGE_SIZE),
      "must be between 1 and maxPageSize",
    )
    .check(
      "delayMaxMs",
      (body.delayMinMs ?? null) === null
        ? (body.delayMaxMs ?? null) === null
        : (body.delayMaxMs ?? null) !== null &&
            between(body.delayMinMs ?? 0, 0, MAX_DELAY_MS) &&
            between(body.delayMaxMs ?? 0, body.delayMinMs ?? 0, MAX_DELAY_MS),
      `give both ends of the latency, from 0 to ${MAX_DELAY_MS}, or neither`,
    )
    .check(
      "failureRate",
      body.failureRate === undefined ||
        body.failureRate === null ||
        between(body.failureRate, 0, 100),
      "must be between 0 and 100",
    )
    .response();
}

export const resourceHandlers = [
  http.get("/api/projects/:projectId/resources", ({ params }) => {
    const project = context(params.projectId);
    if (project instanceof Response) return project;
    const resources =
      currentScenario() === "empty"
        ? []
        : db.state.resources
            .filter((resource) => resource.projectId === project.id)
            .toSorted((a, b) => a.basePath.localeCompare(b.basePath))
            .map(toSummary);
    return HttpResponse.json(resources);
  }),

  http.get("/api/projects/:projectId/resources/:id", ({ params }) => {
    const project = context(params.projectId);
    if (project instanceof Response) return project;
    const resource = db.state.resources.find(
      (candidate) => candidate.projectId === project.id && candidate.id === params.id,
    );
    return resource ? HttpResponse.json(toDetail(resource)) : notFound("Resource");
  }),

  http.post("/api/projects/:projectId/resources", async ({ params, request }) => {
    const project = context(params.projectId);
    if (project instanceof Response) return project;
    const body = await readJson<ResourceRequest>(request);
    if (body instanceof Response) return body;
    const invalid = validate(body);
    if (invalid) return invalid;
    const basePath = body.basePath ?? "";
    if (
      db.state.resources.some(
        (resource) => resource.projectId === project.id && resource.basePath === basePath,
      )
    ) {
      return conflict(`A resource already uses ${basePath}`);
    }
    const fields = body.fields ?? [];
    const records = body.records?.length
      ? body.records
      : generateRecords(fields, GENERATED_RECORDS, idsIn(project.id), project.settings.dataLocale);
    const now = nowIso();
    const resource: StoredResource = {
      id: newId(),
      projectId: project.id,
      name: body.name?.trim() ?? "",
      icon: body.icon ?? null,
      basePath,
      idField:
        body.idField ??
        (fields.some((field) => field.name === "id") ? "id" : (fields[0]?.name ?? "id")),
      fields,
      operations: body.operations ?? ALL_OPERATIONS,
      listFormat: body.listFormat ?? null,
      defaultPageSize: body.defaultPageSize ?? DEFAULT_PAGE_SIZE,
      maxPageSize: body.maxPageSize ?? DEFAULT_MAX_PAGE_SIZE,
      delayMinMs: body.delayMinMs ?? null,
      delayMaxMs: body.delayMaxMs ?? null,
      failureRate: body.failureRate ?? 0,
      failureStatusCode: body.failureStatusCode ?? DEFAULT_FAILURE_STATUS,
      recordCount: records.length,
      records,
      createdAt: now,
      updatedAt: now,
    };
    db.state.resources.push(resource);
    db.commit();
    return HttpResponse.json(toDetail(resource), { status: 201 });
  }),

  http.put("/api/projects/:projectId/resources/:id", async ({ params, request }) => {
    const project = context(params.projectId);
    if (project instanceof Response) return project;
    const resource = db.state.resources.find(
      (candidate) => candidate.projectId === project.id && candidate.id === params.id,
    );
    if (!resource) return notFound("Resource");
    const body = await readJson<ResourceRequest>(request);
    if (body instanceof Response) return body;
    const invalid = validate(body);
    if (invalid) return invalid;
    const basePath = body.basePath ?? "";
    if (
      db.state.resources.some(
        (other) =>
          other !== resource && other.projectId === project.id && other.basePath === basePath,
      )
    ) {
      return conflict(`A resource already uses ${basePath}`);
    }
    // Records keep the values of fields that stay as they were, drop removed ones, and get new
    // values for fields that are new or changed how their values are made.
    const fields = body.fields ?? [];
    const before = new Map(resource.fields.map((field) => [field.name, JSON.stringify(field)]));
    const fresh = generateRecords(
      fields.filter((field) => before.get(field.name) !== JSON.stringify(field)),
      resource.records.length,
      idsIn(project.id),
      project.settings.dataLocale,
    );
    resource.records = resource.records.map((record, index) =>
      Object.fromEntries(
        fields.map((field) => [
          field.name,
          before.get(field.name) === JSON.stringify(field)
            ? record[field.name]
            : fresh[index]?.[field.name],
        ]),
      ),
    );
    // Endpoints whose responses read it follow it to its new path.
    if (basePath !== resource.basePath) {
      for (const endpoint of db.state.endpoints) {
        if (endpoint.projectId !== resource.projectId) continue;
        for (const response of endpoint.responses) {
          if (response.source?.resourcePath === resource.basePath) {
            response.source = { ...response.source, resourcePath: basePath };
          }
        }
      }
    }
    Object.assign(resource, {
      name: body.name?.trim() ?? resource.name,
      icon: body.icon ?? null,
      basePath,
      fields,
      operations: body.operations ?? resource.operations,
      listFormat: body.listFormat === undefined ? resource.listFormat : body.listFormat,
      idField: body.idField ?? resource.idField,
      defaultPageSize: body.defaultPageSize ?? resource.defaultPageSize,
      maxPageSize: body.maxPageSize ?? resource.maxPageSize,
      delayMinMs: body.delayMinMs === undefined ? resource.delayMinMs : body.delayMinMs,
      delayMaxMs: body.delayMaxMs === undefined ? resource.delayMaxMs : body.delayMaxMs,
      failureRate: body.failureRate ?? resource.failureRate,
      failureStatusCode: body.failureStatusCode ?? resource.failureStatusCode,
      recordCount: resource.records.length,
      updatedAt: nowIso(),
    });
    db.commit();
    return HttpResponse.json(toDetail(resource));
  }),

  http.delete("/api/projects/:projectId/resources/:id", ({ params }) => {
    const project = context(params.projectId);
    if (project instanceof Response) return project;
    const resource = db.state.resources.find(
      (candidate) => candidate.projectId === project.id && candidate.id === params.id,
    );
    if (!resource) return notFound("Resource");
    const endpoints = readersOf(resource);
    if (endpoints.length > 0) {
      return HttpResponse.json(
        {
          type: "about:blank",
          title: "Resource in use",
          status: 409,
          detail: `Endpoints answer with its records: ${endpoints.join(", ")}`,
          streams: [],
          webhooks: [],
          endpoints,
        },
        { status: 409, headers: { "Content-Type": "application/problem+json" } },
      );
    }
    db.state.resources = db.state.resources.filter((candidate) => candidate !== resource);
    db.commit();
    return noContent();
  }),
];
