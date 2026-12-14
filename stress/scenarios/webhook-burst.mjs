import http from "node:http";

import { FIELD } from "../lib/api.mjs";
import { sleep } from "../lib/http.mjs";

export const about = "Every record created sends its webhook, also when many are created in a moment.";
export const needsDocker = true;

export async function run({ project, api, load, check, note, pick }) {
  const RECORDS = pick(200, 2000);
  const received = new Map();
  const receiver = http.createServer((request, response) => {
    let text = "";
    request.on("data", (chunk) => (text += chunk));
    request.on("end", () => {
      const note = /"note"\s*:\s*"([^"]+)"/.exec(text)?.[1] ?? "unknown";
      received.set(note, (received.get(note) ?? 0) + 1);
      response.end("ok");
    });
  });
  await new Promise((resolve) => receiver.listen(0, "0.0.0.0", resolve));
  try {
    await project.resource(
      "/orders",
      [{ ...FIELD, name: "id", type: "UUID", unique: true }, { ...FIELD, name: "note", type: "STRING" }],
      { records: [] },
    );
    const webhook = await api.call("POST", `${project.url}/webhooks`, {
      name: "Orders",
      icon: null,
      url: `http://host.docker.internal:${receiver.address().port}/orders`,
      trigger: { kind: "RESOURCE", resourcePath: "/orders", events: ["CREATED"] },
      status: "ACTIVE",
    });
    const create = (note) => ({ method: "POST", path: `${project.mock}/orders`, body: { note } });
    await load({ clients: 1, requests: 1, make: () => create("first") });
    for (let i = 0; i < 10 && !received.has("first"); i++) await sleep(500);
    check("the receiver can be reached", received.has("first"));
    if (!received.has("first")) return;
    await sleep(1500);

    const result = await load({ clients: 10, requests: RECORDS, make: (i) => create(`n${i}`) });
    // They go out at the webhook's pace, 20 a second: it takes as long as it takes, while it moves.
    for (let before = -1; before !== received.size; ) {
      before = received.size;
      await sleep(1500);
    }
    const arrived = received.size - 1;
    const repeated = [...received.values()].filter((times) => times > 1).length;
    const kept = (await api.call("GET", `${project.url}/webhooks/${webhook.id}/deliveries`)).totalElements - 1;
    note(`${result.statuses[201]} records created at ${result.perSecond}/s, ${arrived} webhooks arrived, ${kept} in the deliveries`);
    check("each one arrives", arrived === result.statuses[201], `${arrived} of ${result.statuses[201]}`);
    check("none arrives twice", repeated === 0, repeated ? `${repeated} did` : "");
    // A webhook keeps its newest thousand deliveries.
    const listed = Math.min(result.statuses[201], 900);
    check("they show in the deliveries", kept >= listed, `${kept} listed of ${result.statuses[201]}`);
  } finally {
    receiver.close();
    receiver.closeAllConnections();
  }
}
