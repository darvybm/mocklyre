import { endpoint } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "An endpoint edited while it is called answers its old version or its new one.";

export async function run({ project, api, load, check, note, pick }) {
  const created = await project.endpoint("GET", "/flag", { body: '{"version": 0}' });
  let running = true;
  let edits = 0;
  const editing = (async () => {
    while (running) {
      edits++;
      const next = endpoint("GET", "/flag", { body: `{"version": ${edits}}` });
      await api.call("PUT", `${project.url}/endpoints/${created.id}`, next);
    }
  })();
  let broken = 0;
  let result;
  try {
    result = await load({
      clients: pick(20, 100),
      seconds: pick(12, 45),
      make: () => ({ path: `${project.mock}/flag` }),
      onAnswer: ({ status, text }) => {
        if (status === 200 && !/^\{"version": \d+\}$/.test(text)) broken++;
      },
    });
  } finally {
    running = false;
    await editing;
  }
  note(`${edits} edits meanwhile. ${figures(result)}`);
  check("every request is answered 200", result.unexpected(200) === 0, JSON.stringify(result.statuses));
  check("every answer is whole", broken === 0);
}
