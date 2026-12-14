import { FIELD, ID } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "More clients than the server can keep up with wait longer, but all of them are answered.";

export async function run({ project, load, check, note, pick }) {
  await project.resource("/items", [ID, { ...FIELD, name: "name", type: "STRING" }]);
  const best = { perSecond: 0 };
  for (const clients of pick([25, 100, 300], [25, 100, 300, 1000, 2000])) {
    const result = await load({ clients, seconds: pick(10, 20), make: () => ({ path: `${project.mock}/items` }) });
    note(`${clients} clients: ${figures(result)}`);
    if (result.perSecond > best.perSecond) Object.assign(best, { clients, perSecond: result.perSecond });
    const unanswered = result.unexpected(200);
    check(`${clients} clients: every request is answered`, unanswered === 0, unanswered ? `${unanswered} were not` : "");
    // Beyond this many the wait only tells how many there are.
    if (clients > 300) continue;
    check(`${clients} clients: none waits over 10 s`, result.max < 10_000, `max ${result.max} ms`);
  }
  const after = await load({ clients: 1, seconds: 5, make: () => ({ path: `${project.mock}/items` }) });
  note(`most: ${best.perSecond}/s with ${best.clients} clients`);
  check("it is quick again once they leave", after.p95 < 250, `p95 ${after.p95} ms`);
}
