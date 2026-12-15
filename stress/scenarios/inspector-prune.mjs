import { FIELD, ID } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "A project past the inspector's 500 kept requests goes on answering without pauses.";

export async function run({ project, load, check, note, pick }) {
  await project.resource("/items", [ID, { ...FIELD, name: "name", type: "STRING" }]);
  const request = { path: `${project.mock}/items/1` };
  // Past the limit, every request recorded deletes an older one.
  await load({ clients: 5, requests: 600, make: () => request });
  for (const clients of pick([10, 25, 50], [10, 10, 25, 50, 150])) {
    const result = await load({ clients, seconds: pick(12, 45), make: () => request });
    note(`${clients} clients: ${figures(result)}`);
    check(`${clients} clients: every request is answered`, result.unexpected(200) === 0);
    // With more clients they wait for their turn, not for a lock.
    if (clients > 50) continue;
    const slow = result.over(900);
    check(`${clients} clients: none waits close to a second`, slow === 0, slow ? `${slow} did, up to ${result.max} ms` : "");
  }
}
