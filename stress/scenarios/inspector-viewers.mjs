import http from "node:http";

import { figures, sleep } from "../lib/http.mjs";

export const about = "A browser tab with the inspector open that stops reading does not hold the mocks back.";

export async function run({ project, api, target, load, check, note, pick }) {
  await project.endpoint("GET", "/ping");
  const make = () => ({ path: `${project.mock}/ping?${"x".repeat(1500)}=1` });
  const before = await load({ clients: 20, seconds: 10, make });
  note(`nobody looking: ${figures(before)}`);

  const viewers = Array.from({ length: 5 }, (_, i) => {
    const viewer = { events: 0, status: 0 };
    viewer.request = http.get(
      new URL(`${project.url}/requests/stream`, target.base),
      { agent: false, headers: { cookie: api.cookie } },
      (response) => {
        viewer.status = response.statusCode;
        response.on("error", () => {});
        // The last one connects and never reads, as a tab the browser put to sleep.
        if (i === 4) return response.pause();
        response.on("data", (chunk) => (viewer.events += String(chunk).split("event:").length - 1));
      },
    );
    viewer.request.on("error", () => {});
    return viewer;
  });
  await sleep(1000);
  check("the viewers connect", viewers.every(({ status }) => status === 200), viewers.map(({ status }) => status).join(", "));
  const during = [];
  for (let part = 0; part < pick(4, 8); part++) {
    const result = await load({ clients: 20, seconds: 15, make });
    during.push(result);
    note(`one stuck, part ${part + 1}: ${figures(result)}`);
  }
  for (const { request } of viewers) request.destroy();
  const unanswered = during.reduce((sum, result) => sum + result.unexpected(200), 0);
  const paused = during.reduce((sum, result) => sum + result.over(900), 0);
  check("every request is answered", unanswered === 0, unanswered ? `${unanswered} were not` : "");
  check("none waits close to a second", paused === 0, paused ? `${paused} did, up to ${Math.max(...during.map(({ max }) => max))} ms` : "");
  check("the other viewers see the requests", viewers.slice(0, 4).every(({ events }) => events > 0));
}
