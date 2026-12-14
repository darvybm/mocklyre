// The management API as the scenarios use it: a signed-in session and the pieces they create.

import { send } from "./http.mjs";

export const FIELD = { generator: null, args: [], required: true, unique: false, references: null };
export const ID = { ...FIELD, name: "id", type: "INTEGER", unique: true };
export const ALL = ["LIST", "GET", "CREATE", "REPLACE", "UPDATE", "DELETE"];

export class Api {
  #base;
  #cookies = {};

  constructor(base) {
    this.#base = base;
  }

  get cookie() {
    return Object.entries(this.#cookies).map((pair) => pair.join("=")).join("; ");
  }

  async call(method, path, body, { allow = [] } = {}) {
    const answer = await send(this.#base, {
      method,
      path,
      body,
      timeoutMs: 180_000,
      headers: {
        cookie: this.cookie,
        ...(this.#cookies["XSRF-TOKEN"] ? { "x-xsrf-token": this.#cookies["XSRF-TOKEN"] } : {}),
      },
    });
    for (const line of answer.headers["set-cookie"] ?? []) {
      const [, name, value] = /^([^=]+)=([^;]*)/.exec(line);
      this.#cookies[name] = value;
    }
    const failed = answer.status < 200 || answer.status > 299;
    if (failed && !allow.includes(answer.status)) {
      throw new Error(`${method} ${path} answered ${answer.status} ${answer.error ?? answer.text.slice(0, 500)}`);
    }
    return answer.text && answer.headers["content-type"]?.includes("json")
      ? JSON.parse(answer.text)
      : answer.text;
  }

  async signIn(username, password) {
    // Any answer brings the CSRF cookie the login needs.
    await this.call("GET", "/api/me", undefined, { allow: [401] });
    await this.call("POST", "/api/auth/login", { username, password });
    await this.call("GET", "/api/me");
  }

  async project(name) {
    const project = await this.call("POST", "/api/projects", { name: `${name} ${Date.now()}` });
    return new Project(this, project);
  }
}

export class Project {
  constructor(api, { id, publicId }) {
    this.api = api;
    this.id = id;
    this.publicId = publicId;
    this.url = `/api/projects/${id}`;
    this.mock = `/m/${publicId}`;
  }

  resource(basePath, fields, more = {}) {
    return this.api.call("POST", `${this.url}/resources`, {
      name: basePath.slice(1),
      icon: null,
      basePath,
      fields,
      operations: ALL,
      ...more,
    });
  }

  regenerate(resource, count) {
    return this.api.call("POST", `${this.url}/resources/${resource.id}/records/regenerate`, { count });
  }

  /** How many records the resource has, read from the management API. */
  async count(resource) {
    const page = await this.api.call("GET", `${this.url}/resources/${resource.id}/records?size=1`);
    return page.totalElements;
  }

  endpoint(method, pathTemplate, response = {}, more = {}) {
    return this.api.call("POST", `${this.url}/endpoints`, endpoint(method, pathTemplate, response, more));
  }

  remove() {
    return this.api.call("DELETE", this.url, undefined, { allow: [404] });
  }
}

/** A p-endpoint with a single response. */
export function endpoint(method, pathTemplate, response = {}, more = {}) {
  return {
    name: `${method} ${pathTemplate}`,
    description: "",
    method,
    pathTemplate,
    enabled: true,
    authMode: "NONE",
    responses: [
      {
        name: "OK",
        defaultResponse: true,
        priority: 0,
        matchMode: "ALL",
        statusCode: 200,
        contentType: "application/json",
        headers: {},
        body: '{"ok": true}',
        templated: false,
        delayMinMs: 0,
        delayMaxMs: 0,
        failureRate: 0,
        rules: [],
        ...response,
      },
    ],
    ...more,
  };
}
