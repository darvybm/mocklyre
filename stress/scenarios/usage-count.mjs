import { figures, sleep } from "../lib/http.mjs";

export const about = "The usage of an endpoint counts every request it answered.";

export async function run({ project, api, load, check, note, pick }) {
  const REQUESTS = pick(3000, 30_000);
  const endpoint = await project.endpoint("GET", "/ping");
  const result = await load({ clients: pick(20, 60), requests: REQUESTS, make: () => ({ path: `${project.mock}/ping` }) });
  note(figures(result));
  check("every request is answered", result.unexpected(200) === 0);
  let counted = -1;
  // Requests are recorded after they are answered: wait until the count stops moving.
  for (let i = 0; i < 60; i++) {
    await sleep(1000);
    const usage = await api.call("GET", `${project.url}/usage`);
    const now = usage.endpoints.find(({ endpointId }) => endpointId === endpoint.id)?.requests ?? 0;
    if (now === counted) break;
    counted = now;
  }
  check("the usage counts them all", counted === REQUESTS, `${counted} of ${REQUESTS}`);
}
