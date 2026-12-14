/** Base of the problem type URIs sent by the server (RFC 9457), e.g. `.../problems/validation-error`. */
const PROBLEM_TYPE_BASE = "https://mocklyre.darvybm.com/problems/";

/** Problem type used when the request never reached the server or its answer was unreadable. */
export const NETWORK_ERROR = "network-error";

export interface FieldError {
  /** Path of the invalid field, such as `username` or `settings.defaultDelayMs`. */
  field: string;
  message: string;
}

interface ProblemBody {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  errors?: FieldError[];
  usedBy?: unknown;
  route?: unknown;
  streams?: unknown;
  webhooks?: unknown;
  endpoints?: unknown;
}

/** What already answers at a path: a stream, a p-endpoint or a resource, and its route. */
export interface PathOwner {
  kind: "stream" | "endpoint" | "resource";
  route: string;
}

function isOwnerKind(value: unknown): value is PathOwner["kind"] {
  return value === "stream" || value === "endpoint" || value === "resource";
}

/** A failed API call, built from the server's problem details. */
export class ApiError extends Error {
  override readonly name = "ApiError";

  readonly status: number;
  /** Short problem type, e.g. `invalid-credentials`, `validation-error` or `not-found`. */
  readonly type: string;
  readonly title: string;
  readonly detail: string | undefined;
  readonly fieldErrors: readonly FieldError[];
  /** On `path-in-use`: what already answers at the path. */
  readonly pathOwner: PathOwner | undefined;
  /** On `resource-in-use`: the paths of the streams that read the resource. */
  readonly readers: readonly string[];
  /** On `resource-in-use` and `stream-in-use`: the names of the webhooks it triggers. */
  readonly listeners: readonly string[];
  /** On `resource-in-use`: the endpoints whose responses read it, such as "GET /users/me". */
  readonly endpoints: readonly string[];

  constructor(status: number, problem: ProblemBody = {}) {
    const title = problem.title ?? "Request failed";
    super(problem.detail ?? title);
    this.status = status;
    this.type = shortType(problem.type, status);
    this.title = title;
    this.detail = problem.detail;
    this.fieldErrors = Array.isArray(problem.errors) ? problem.errors : [];
    this.pathOwner =
      isOwnerKind(problem.usedBy) && typeof problem.route === "string"
        ? { kind: problem.usedBy, route: problem.route }
        : undefined;
    this.readers = Array.isArray(problem.streams)
      ? problem.streams.filter((path): path is string => typeof path === "string")
      : [];
    this.listeners = Array.isArray(problem.webhooks)
      ? problem.webhooks.filter((name): name is string => typeof name === "string")
      : [];
    this.endpoints = Array.isArray(problem.endpoints)
      ? problem.endpoints.filter((route): route is string => typeof route === "string")
      : [];
  }

  static fromResponse(response: Response, body: unknown): ApiError {
    return new ApiError(response.status, isProblemBody(body) ? body : {});
  }

  static network(cause: unknown): ApiError {
    const error = new ApiError(0, {
      type: NETWORK_ERROR,
      title: "Network error",
      detail: "The server could not be reached.",
    });
    error.cause = cause;
    return error;
  }

  is(type: string): boolean {
    return this.type === type;
  }
}

function shortType(type: string | undefined, status: number): string {
  if (!type || type === "about:blank") {
    return `http-${status}`;
  }
  return type.startsWith(PROBLEM_TYPE_BASE) ? type.slice(PROBLEM_TYPE_BASE.length) : type;
}

function isProblemBody(body: unknown): body is ProblemBody {
  return typeof body === "object" && body !== null;
}
