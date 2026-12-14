import { figures } from "../lib/http.mjs";

export const about = "The inspector shows each request as soon as it is answered, also after a burst.";

const KEPT = 500;

export async function run({ project, api, send, load, check, note, pick }) {
  await project.endpoint("GET", "/ping");
  const list = (query = "") => api.call("GET", `${project.url}/requests${query}`);

  const ROUNDS = pick(50, 200);
  let missed = 0;
  for (let i = 0; i < ROUNDS; i++) {
    await send({ path: `${project.mock}/ping?round=${i}` });
    if ((await list())[0]?.query !== `round=${i}`) missed++;
  }
  check("a request is listed once it is answered", missed === 0, `${missed} of ${ROUNDS} were not`);

  const burst = await load({
    clients: 20,
    requests: pick(3000, 20_000),
    make: (i) => ({ path: `${project.mock}/ping?n=${i}` }),
  });
  note(`burst: ${figures(burst)}`);
  check("every request is answered", burst.unexpected(200) === 0);
  const shown = await list();
  const numbers = new Set(shown.map(({ query }) => Number(query.slice(2))));
  // The 20 clients finish in any order, so the oldest kept may vary by as many.
  const latest = Array.from({ length: KEPT - 40 }, (_, i) => burst.total - 1 - i);
  const gone = latest.filter((number) => !numbers.has(number)).length;
  check(`it keeps ${KEPT}`, shown.length >= KEPT, `${shown.length}`);
  check("the latest are all there, each once", gone === 0 && numbers.size === shown.length, `${gone} missing`);

  const detail = await api.call("GET", `${project.url}/requests/${shown[0].id}`);
  check("the newest one opens", detail.query === shown[0].query);
  await api.call("DELETE", `${project.url}/requests`);
  check("cleared, none comes back", (await list()).length === 0);
}
