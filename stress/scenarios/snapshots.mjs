import { FIELD } from "../lib/api.mjs";
import { figures } from "../lib/http.mjs";

export const about = "Snapshots taken and restored while records are written keep whole lists.";

export async function run({ project, api, load, check, note, pick }) {
  const size = pick(10_000, 90_000);
  const resource = await project.resource("/events", [
    { ...FIELD, name: "id", type: "UUID", unique: true },
    { ...FIELD, name: "kind", type: "STRING", generator: "commerce.department" },
  ]);
  await project.regenerate(resource, size);
  const snapshot = await api.call("POST", `${project.url}/snapshots`, { name: "Start" });
  let running = true;
  const seconds = [];
  const problems = [];
  const restoring = (async () => {
    for (let i = 0; i < pick(5, 10); i++) {
      const started = performance.now();
      try {
        const { restoredRecords } = await api.call("POST", `${project.url}/snapshots/${snapshot.id}/restore`);
        if (restoredRecords !== size) problems.push(`restored ${restoredRecords}`);
      } catch (error) {
        problems.push(error.message);
      }
      seconds.push(((performance.now() - started) / 1000).toFixed(1));
    }
    running = false;
  })();
  const parts = [];
  while (running) {
    parts.push(
      await load({
        clients: pick(8, 30),
        seconds: 2,
        make: (i) =>
          i % 2
            ? { path: `${project.mock}/events?size=5` }
            : { method: "POST", path: `${project.mock}/events`, body: { kind: "new" } },
      }),
    );
  }
  await restoring;
  note(`restores took ${seconds.join(", ")} s`);
  for (const part of parts.slice(0, 3)) note(figures(part));
  const failed = parts.reduce((sum, part) => sum + part.unexpected(200, 201), 0);
  check("every request is answered meanwhile", failed === 0, failed ? `${failed} were not` : "");
  check("every restore brings the whole list", problems.length === 0, problems.slice(0, 3).join("; "));
  await api.call("POST", `${project.url}/snapshots/${snapshot.id}/restore`);
  const count = await project.count(resource);
  check("after the last one the list is the snapshot's", count === size, `${count} of ${size}`);
}
