import { FIELD } from "../lib/api.mjs";
import { figures, sleep } from "../lib/http.mjs";

export const about = "Every record created reaches the PostgreSQL the project is connected to.";
export const needsDocker = true;

export async function run({ project, api, target, load, check, note, pick }) {
  const RECORDS = pick(1000, 15_000);
  // The server's own database plays the external one, in a table apart.
  const table = `stress_events_${Date.now()}`;
  const resource = await project.resource("/orders", [
    { ...FIELD, name: "id", type: "UUID", unique: true },
    { ...FIELD, name: "note", type: "STRING" },
  ]);
  const connection = await api.call("POST", `${project.url}/connections`, {
    name: "Warehouse",
    kind: "POSTGRESQL",
    settings: { host: "postgres", port: 5432, database: "mocklyre", username: "mocklyre", tls: false },
    secrets: { password: "mocklyre" },
  });
  const destination = await api.call("POST", `${project.url}/resources/${resource.id}/destinations`, {
    connectionId: connection.id,
    enabled: true,
    target: table,
    format: "JSON",
    partitionKey: null,
    batchSize: 500,
    batchIntervalMs: 500,
    compression: "NONE",
    applyChaos: false,
    operations: ["CREATED"],
  });
  const result = await load({
    clients: pick(20, 60),
    requests: RECORDS,
    make: (i) => ({ method: "POST", path: `${project.mock}/orders`, body: { note: `n${i}` } }),
  });
  note(figures(result));
  const created = result.statuses[201] ?? 0;
  let rows = -1;
  for (let i = 0; i < 30; i++) {
    await sleep(2000);
    const now = Number(await target.sql(`SELECT count(*) FROM ${table}`).catch(() => 0));
    if (now === rows && now > 0) break;
    rows = now;
  }
  const [{ sentCount, lastError }] = (
    await api.call("GET", `${project.url}/resources/${resource.id}/destinations`)
  ).filter(({ id }) => id === destination.id);
  if (lastError) note(`last error: ${lastError}`);
  check("every record is created", created === RECORDS, `${created} of ${RECORDS}`);
  check("every one reaches the table once", rows === created, `${rows} of ${created}`);
  check("the panel counts what was sent", sentCount === rows, `it says ${sentCount}`);
  await target.sql(`DROP TABLE IF EXISTS ${table}`);
}
