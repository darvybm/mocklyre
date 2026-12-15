import http from "node:http";

import { sleep } from "../lib/http.mjs";

export const about = "A fast stream reaches hundreds of clients whole, with one of them not reading at all.";

/** An SSE client that keeps the numbers of the events it gets. */
function listen(base, path, { reads = true } = {}) {
  const client = { ids: [], ended: false, status: 0 };
  client.request = http.get(new URL(path, base), { agent: false }, (response) => {
    client.status = response.statusCode;
    response.on("close", () => (client.ended = true));
    response.on("error", () => {});
    if (!reads) return response.pause();
    let rest = "";
    response.setEncoding("utf8");
    response.on("data", (chunk) => {
      const lines = (rest + chunk).split("\n");
      rest = lines.pop();
      for (const line of lines) if (line.startsWith("id: ")) client.ids.push(Number(line.slice(4)));
    });
  });
  client.request.on("error", (error) => {
    client.ended = true;
    client.error = error.code;
  });
  return client;
}

export async function run({ project, api, target, send, check, note, pick }) {
  const CLIENTS = pick(200, 1000);
  const PER_MINUTE = pick(6000, 30_000);
  const stream = await api.call("POST", `${project.url}/streams`, {
    name: "Prices",
    icon: null,
    path: "/prices",
    channel: "SSE",
    status: "RUNNING",
    source: "FIELDS",
    template: "STOCKS",
    resourcePath: null,
    resourceMode: null,
    eventsPerMinute: PER_MINUTE,
    entityCount: 1,
  });
  const path = `${project.mock}${stream.path}`;
  const clients = Array.from({ length: CLIENTS }, () => listen(target.base, path));
  const stuck = listen(target.base, path, { reads: false });
  await project.endpoint("GET", "/ping");
  await sleep(5000);
  const from = clients.map(({ ids }) => ids.length);
  await sleep(20_000);
  const ping = await send({ path: `${project.mock}/ping` });
  const counts = clients.map(({ ids }, i) => ids.length - from[i]);
  const refused = clients.filter(({ status }) => status !== 200).length;
  const cut = clients.filter(({ ended }) => ended).length;
  const gaps = clients.filter(({ ids }) => ids.some((id, i) => i > 0 && id !== ids[i - 1] + 1)).length;
  note(`in 20 s, between ${Math.min(...counts)} and ${Math.max(...counts)} events per client; a request meanwhile took ${Math.round(ping.ms)} ms`);
  check("every client connects", refused === 0, refused ? `${refused} did not` : "");
  check("none is disconnected", cut === 0, cut ? `${cut} were` : "");
  check("none misses an event or gets it out of order", gaps === 0, gaps ? `${gaps} clients did` : "");
  const expected = (PER_MINUTE / 60) * 20;
  check("events come at the rate asked for", Math.min(...counts) > expected * 0.9, `${Math.min(...counts)} of ${expected}`);
  for (const client of [...clients, stuck]) client.request.destroy();
  await sleep(4000);
  const left = await api.call("GET", `${project.url}/streams/${stream.id}`);
  check("clients that leave are let go", left.clients === 0, `${left.clients} still counted`);
}
