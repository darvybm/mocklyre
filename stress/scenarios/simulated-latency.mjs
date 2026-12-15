import { figures } from "../lib/http.mjs";

export const about = "Many requests waiting on a simulated latency hold up neither each other nor the rest.";

export async function run({ project, load, check, note, pick }) {
  const waiting = pick(300, 500);
  await project.endpoint("GET", "/slow", { delayMinMs: 2000, delayMaxMs: 2000 });
  await project.endpoint("GET", "/quick");
  // So the first wave does not measure the server warming up.
  await load({ clients: 20, requests: 2000, make: () => ({ path: `${project.mock}/quick` }) });
  const [slow, quick] = await Promise.all([
    load({ clients: waiting, seconds: pick(12, 30), make: () => ({ path: `${project.mock}/slow` }) }),
    load({ clients: 5, seconds: pick(12, 30), make: () => ({ path: `${project.mock}/quick` }) }),
  ]);
  note(`${waiting} clients on the slow one: ${figures(slow)}`);
  note(`5 clients on the quick one: ${figures(quick)}`);
  check("every request is answered", slow.unexpected(200) + quick.unexpected(200) === 0);
  check("the slow ones take their 2 s and not much more", slow.p95 < 3500, `p95 ${slow.p95} ms`);
  check("the quick ones stay quick", quick.p95 < 250 && quick.p99 < 1000, `p95 ${quick.p95} ms, p99 ${quick.p99} ms`);
}
