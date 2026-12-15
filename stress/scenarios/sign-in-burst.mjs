import { figures } from "../lib/http.mjs";
import { Api } from "../lib/api.mjs";

export const about = "Many people signing in at once all get in, and the mocks stay quick.";

export async function run({ project, target, load, check, note, pick }) {
  await project.endpoint("GET", "/ping");
  const ping = { clients: 5, make: () => ({ path: `${project.mock}/ping` }) };
  const people = pick(40, 200);
  let failed = 0;
  let running = true;
  const started = performance.now();
  const signing = Promise.all(
    Array.from({ length: people }, () => new Api(target.base).signIn("admin", target.password).catch(() => failed++)),
  ).then(() => (running = false));
  const parts = [];
  while (running) parts.push(await load({ ...ping, seconds: 1 }));
  await signing;
  const worst = parts.sort((a, b) => b.p95 - a.p95)[0];
  note(`${people} signed in within ${((performance.now() - started) / 1000).toFixed(1)} s; mocks in their worst second: ${figures(worst)}`);
  check("everyone gets in", failed === 0, failed ? `${failed} did not` : "");
  check("the mocks stay quick", worst.p95 < 500, `p95 ${worst.p95} ms`);
}
