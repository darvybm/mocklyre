import { FIELD, ID, Project } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "Large projects exported and imported at once come out whole and leave the mocks answering.";

export async function run({ project, api, load, check, note, pick }) {
  const size = pick(5000, 30_000);
  const at = pick(3, 6);
  const resource = await project.resource("/products", [
    ID,
    { ...FIELD, name: "name", type: "STRING", generator: "commerce.productName" },
  ]);
  await project.regenerate(resource, size);
  await project.endpoint("GET", "/ping");
  let running = true;
  const refused = [];
  const work = (async () => {
    const started = performance.now();
    try {
      const done = await Promise.allSettled(
        Array.from({ length: at }, async () => {
          const file = await api.call("POST", `${project.url}/export/file`, {
            items: null,
            records: true,
            format: "JSON",
          });
          const content = typeof file === "string" ? file : JSON.stringify(file);
          const result = await api.call("POST", "/api/projects/import", { content, preview: false, actions: {}, response: null });
          return result;
        }),
      );
      for (const { reason } of done) if (reason) refused.push(reason.message);
    } finally {
      note(`${at} exports and imports of ${size} records in ${((performance.now() - started) / 1000).toFixed(1)} s`);
      running = false;
    }
  })();
  work.catch(() => {});
  const parts = [];
  while (running) parts.push(await load({ clients: 10, seconds: 2, make: () => ({ path: `${project.mock}/ping` }) }));
  const worst = parts.sort((a, b) => b.p95 - a.p95)[0];
  note(`mocks meanwhile, in their worst 2 s: ${figures(worst)}`);
  await work;
  check("every import is accepted", refused.length === 0, refused.length ? `${refused.length} of ${at} were not: ${refused[0].slice(0, 250)}` : "");
  check("the mocks go on answering", parts.every((part) => part.unexpected(200) === 0));
  check("and quickly", worst.p95 < 500, `p95 ${worst.p95} ms`);
  const all = (await api.call("GET", "/api/projects?size=100")).content;
  const ours = all.filter(({ name, id }) => id !== project.id && name.startsWith("stress import-export"));
  const counts = [];
  for (const { id, publicId } of ours) {
    const copy = new Project(api, { id, publicId });
    const [list] = await api.call("GET", `${copy.url}/resources`);
    counts.push(list ? await copy.count(list) : 0);
    await copy.remove();
  }
  check("every copy made has all the records", counts.length === at - refused.length && counts.every((count) => count === size), counts.join(", "));
}
