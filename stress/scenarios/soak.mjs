import { FIELD, ID } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "Several projects used at once, in every way, stay correct and as quick as at first.";

/** A project with related resources, rules, templates with fake data and authentication. */
async function build(api, i) {
  const project = await api.project(`soak ${i}`);
  await project.resource("/authors", [ID, { ...FIELD, name: "name", type: "STRING", generator: "person.fullName" }]);
  await project.resource("/books", [
    { ...FIELD, name: "id", type: "UUID", unique: true },
    { ...FIELD, name: "title", type: "STRING", generator: "commerce.productName" },
    { ...FIELD, name: "authorId", type: "INTEGER", references: "/authors" },
  ]);
  const base = { matchMode: "ALL", contentType: "application/json", headers: {}, delayMinMs: 0, delayMaxMs: 0, failureRate: 0 };
  await project.endpoint("POST", "/coupons", {}, {
    responses: [
      { ...base, name: "No", defaultResponse: true, priority: 0, statusCode: 422, body: "{}", templated: false, rules: [] },
      {
        ...base,
        name: "Yes",
        defaultResponse: false,
        priority: 1,
        statusCode: 200,
        templated: true,
        body: '{"code": "{{request.body.code}}", "id": "{{uuid}}", "by": "{{faker.person.fullName}}"}',
        rules: [{ source: "BODY", key: "$.code", operator: "EQUALS", value: "SAVE10" }],
      },
    ],
  });
  await project.endpoint("GET", "/private", {}, {
    authMode: "CUSTOM",
    auth: { type: "API_KEY", apiKeyHeader: "X-Api-Key", apiKeyValue: `key-${i}` },
  });
  return project;
}

export async function run({ api, load, check, note, pick, target }) {
  const projects = [];
  for (let i = 0; i < pick(3, 15); i++) projects.push(await build(api, i));
  const uses = [
    ["list with its relation", 200, () => ({ path: "/books?_expand=authorId&size=20" })],
    ["list", 200, () => ({ path: "/authors?sort=name" })],
    ["one record", 200, (i) => ({ path: `/authors/${(i % 20) + 1}` })],
    ["create", 201, (i) => ({ method: "POST", path: "/books", body: { title: `t${i}`, authorId: (i % 20) + 1 } })],
    ["rule that matches", 200, () => ({ method: "POST", path: "/coupons", body: { code: "SAVE10" } })],
    ["rule that does not", 422, () => ({ method: "POST", path: "/coupons", body: { code: "x" } })],
    ["with its key", 200, (_, at) => ({ path: "/private", headers: { "x-api-key": `key-${at}` } })],
    ["with another key", 401, () => ({ path: "/private", headers: { "x-api-key": "other" } })],
    ["no such route", 404, () => ({ path: "/nothing" })],
  ];
  const wrong = {};
  const minutes = [];
  try {
    for (let minute = 1; minute <= pick(2, 8); minute++) {
      const result = await load({
        clients: pick(15, 50),
        seconds: pick(20, 60),
        make: (i) => {
          const at = i % projects.length;
          const [name, expected, make] = uses[Math.floor(i / projects.length) % uses.length];
          const request = make(i, at);
          return { ...request, path: projects[at].mock + request.path, name, expected };
        },
        onAnswer: ({ status, error, text }, { name, expected }) => {
          if (status === expected && (name !== "rule that matches" || JSON.parse(text).code === "SAVE10")) return;
          const key = `${name}: ${status} ${error ?? ""}`;
          wrong[key] = (wrong[key] ?? 0) + 1;
        },
      });
      minutes.push(result);
      note(`part ${minute}: ${figures(result)}${target.inspectable ? `, ${await target.memory()} MiB` : ""}`);
    }
  } finally {
    for (const project of projects) await project.remove();
  }
  check("every answer is the expected one", Object.keys(wrong).length === 0, JSON.stringify(wrong));
  const [first, last] = [minutes[0], minutes.at(-1)];
  check("it does not slow down", last.p95 < Math.max(100, first.p95 * 2), `p95 from ${first.p95} to ${last.p95} ms`);
  const paused = minutes.reduce((sum, result) => sum + result.over(3000), 0);
  check("no request waits over 3 s", paused === 0, paused ? `${paused} did` : "");
}
