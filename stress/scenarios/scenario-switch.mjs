import { FIELD, ID } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "Scenarios switched while the project is called, and their rate limit, do what they say.";

export async function run({ project, api, load, check, note, pick }) {
  await project.resource("/items", [ID, { ...FIELD, name: "name", type: "STRING" }]);
  const make = () => ({ path: `${project.mock}/items` });
  const scenario = (name, preset) =>
    api.call("POST", `${project.url}/scenarios`, { name, slug: name, preset });
  const all = [await scenario("down", "SERVER_DOWN"), await scenario("empty", "EMPTY_DATA")];
  let running = true;
  let switches = 0;
  const switching = (async () => {
    while (running) {
      const next = all[switches++ % 3];
      if (next) await api.call("POST", `${project.url}/scenarios/${next.id}/activate`);
      else await api.call("DELETE", `${project.url}/scenarios/active`);
    }
  })();
  const seen = {};
  let result;
  try {
    result = await load({
      clients: pick(20, 100),
      seconds: pick(12, 45),
      make,
      onAnswer: ({ status, text }) => {
        const what = status === 200 ? `200 with ${JSON.parse(text).length}` : String(status);
        seen[what] = (seen[what] ?? 0) + 1;
      },
    });
  } finally {
    running = false;
    await switching;
  }
  note(`${switches} switches meanwhile. ${figures(result)}`);
  const odd = Object.keys(seen).filter((what) => !["200 with 20", "200 with 0", "503"].includes(what));
  check("every answer is of one of the scenarios", odd.length === 0, JSON.stringify(seen));

  const limited = await scenario("limited", "RATE_LIMITED");
  await api.call("POST", `${project.url}/scenarios/${limited.id}/activate`);
  const burst = await load({ clients: pick(50, 300), requests: pick(300, 3000), make });
  check("the rate limit lets through exactly 10 a minute", burst.statuses[200] === 10, JSON.stringify(burst.statuses));
}
