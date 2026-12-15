import { FIELD, ID } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "Records created at once, without an id, all get one of their own.";

export async function run({ project, load, check, note, pick }) {
  const REQUESTS = pick(1000, 5000);
  const resource = await project.resource("/orders", [ID, { ...FIELD, name: "note", type: "STRING" }]);
  const before = await project.count(resource);
  const ids = [];
  const refused = {};
  const result = await load({
    clients: pick(20, 60),
    requests: REQUESTS,
    make: (i) => ({ method: "POST", path: `${project.mock}/orders`, body: { note: `n${i}` } }),
    onAnswer: ({ status, text }) => {
      if (status === 201) ids.push(JSON.parse(text).id);
      else refused[status] ??= text.slice(0, 200);
    },
  });
  note(figures(result));
  for (const [status, text] of Object.entries(refused)) note(`first ${status}: ${text}`);
  const lost = result.unexpected(201);
  check("every record is created", lost === 0, lost ? `${lost} of ${REQUESTS} were not` : "");
  check("no two records share an id", new Set(ids).size === ids.length);
  const stored = (await project.count(resource)) - before;
  check("the resource keeps every record it said it created", stored === ids.length, `${stored} of ${ids.length}`);
}
