import { fork } from "node:child_process";

export const about = "A fast stream reaches every WebSocket client with the same events in the same order.";

const PER_PROCESS = 25;
const SECONDS = 20;

export async function run({ project, api, target, check, note, pick }) {
  const processes = pick(4, 12);
  const perMinute = pick(6000, 12_000);
  const stream = await api.call("POST", `${project.url}/streams`, {
    name: "Prices",
    icon: null,
    path: "/prices",
    channel: "WEBSOCKET",
    status: "RUNNING",
    source: "FIELDS",
    template: "STOCKS",
    resourcePath: null,
    resourceMode: null,
    eventsPerMinute: perMinute,
    entityCount: 1,
  });
  const url = new URL(`${project.mock}${stream.path}`, target.base);
  url.protocol = "ws:";
  const groups = await Promise.all(
    Array.from(
      { length: processes },
      () =>
        new Promise((resolve, reject) => {
          const child = fork(new URL("../lib/ws-clients.mjs", import.meta.url), [url.href, PER_PROCESS, 6, SECONDS]);
          child.on("message", resolve);
          child.on("error", reject);
        }),
    ),
  );
  const clients = groups.flat();
  const counts = clients.map(({ events }) => events);
  const unopened = clients.filter(({ opened }) => !opened).length;
  const cut = clients.filter((client) => client.opened && client.cut).length;
  // They do not start counting at the same event: they are compared from the middle of the first.
  const all = clients[0].kept;
  const sample = all.slice(Math.floor(all.length / 2), Math.floor(all.length / 2) + 200);
  const different = clients.filter(({ kept }) => {
    const at = kept.indexOf(sample[0]);
    return at < 0 || sample.some((event, i) => at + i < kept.length && kept[at + i] !== event);
  }).length;
  note(`${clients.length} clients; in ${SECONDS} s, between ${Math.min(...counts)} and ${Math.max(...counts)} events each`);
  check("every client connects", unopened === 0, unopened ? `${unopened} did not` : "");
  check("none is disconnected", cut === 0, cut ? `${cut} were` : "");
  check("all get the same events in the same order", sample.length > 0 && different === 0, different ? `${different} did not` : "");
  const expected = (perMinute / 60) * SECONDS;
  check("events come at the rate asked for", Math.min(...counts) > expected * 0.9, `${Math.min(...counts)} of ${expected}`);
}
