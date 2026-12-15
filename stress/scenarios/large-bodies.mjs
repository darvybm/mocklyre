import { FIELD, ID } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "Bodies close to the 1 MB limit, sent at once, do not exhaust the memory.";

export async function run({ project, load, check, note, pick }) {
  await project.endpoint("POST", "/uploads");
  const body = JSON.stringify({ text: "x".repeat(950_000) });
  const result = await load({ clients: pick(30, 200), seconds: pick(15, 45), make: () => ({ method: "POST", path: `${project.mock}/uploads`, body }) });
  note(figures(result));
  check("every request is answered", result.unexpected(200) === 0);
  await project.resource("/files", [ID, { ...FIELD, name: "text", type: "STRING" }], { records: [{ id: 1, text: "a" }] });
  const over = await load({
    clients: 10,
    requests: 50,
    make: () => ({ method: "PATCH", path: `${project.mock}/files/1`, body: { text: "x".repeat(1_100_000) } }),
  });
  check("a body over the limit is refused with 413", over.unexpected(413) === 0, JSON.stringify(over.statuses) + JSON.stringify(over.errors));
}
