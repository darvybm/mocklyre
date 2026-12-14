export const about = "An endpoint set to fail its first calls fails exactly that many, however they arrive.";

export async function run({ project, load, send, check, note, pick }) {
  const TIMES = pick(50, 500);
  const REQUESTS = TIMES * 8;
  const endpoint = await project.endpoint("POST", "/charges", {}, {
    checks: { signature: null, failFirst: { times: TIMES, status: 503 } },
  });
  for (let round = 1; round <= 5; round++) {
    const result = await load({
      clients: pick(40, 200),
      requests: REQUESTS,
      make: () => ({ method: "POST", path: `${project.mock}/charges`, body: {} }),
    });
    const failures = result.statuses[503] ?? 0;
    check(`round ${round}: ${TIMES} fail and the rest do not`, failures === TIMES && result.statuses[200] === REQUESTS - TIMES, JSON.stringify(result.statuses));
    const reset = await send({
      method: "POST",
      path: `${project.mock}/_endpoints/${endpoint.id}/reset`,
      headers: { "x-control-key": endpoint.controlKey },
    });
    if (reset.status > 299) note(`reset answered ${reset.status}`);
  }
}
