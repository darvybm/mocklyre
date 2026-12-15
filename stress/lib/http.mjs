// A small HTTP client over node:http, and the load generator the scenarios use.

import http from "node:http";

export const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** One request. It never throws: a connection that fails answers status 0 and its error code. */
export function send(base, { method = "GET", path, body, headers = {}, agent, timeoutMs = 60_000 }) {
  const payload = body === undefined || typeof body === "string" ? body : JSON.stringify(body);
  const started = performance.now();
  return new Promise((resolve) => {
    const done = (status, text, extra = {}) =>
      resolve({ status, text, ms: performance.now() - started, headers: {}, ...extra });
    const request = http.request(
      new URL(path, base),
      {
        method,
        agent,
        headers: {
          ...(payload === undefined
            ? {}
            : { "content-type": "application/json", "content-length": Buffer.byteLength(payload) }),
          ...headers,
        },
      },
      (response) => {
        const chunks = [];
        response.on("data", (chunk) => chunks.push(chunk));
        response.on("end", () =>
          done(response.statusCode, Buffer.concat(chunks).toString("utf8"), {
            headers: response.headers,
          }),
        );
        response.on("error", (error) => done(0, "", { error: error.code ?? error.message }));
      },
    );
    request.setTimeout(timeoutMs, () => request.destroy(new Error("TIMEOUT")));
    request.on("error", (error) => done(0, "", { error: error.code ?? error.message }));
    request.end(payload);
  });
}

/**
 * Sends requests from several clients at once, each one waiting for its answer before the next,
 * until there were `requests` of them or `seconds` went by.
 *
 * @param make what to send, from the request's number and its client's
 * @param onAnswer called with each answer, the request and its client
 */
export async function load(base, { clients, requests = Infinity, seconds = Infinity, make, onAnswer }) {
  const agent = new http.Agent({ keepAlive: true, maxSockets: clients });
  const statuses = {};
  const errors = {};
  const times = [];
  const started = performance.now();
  let next = 0;
  await Promise.all(
    Array.from({ length: clients }, async (_, client) => {
      while (next < requests && performance.now() - started < seconds * 1000) {
        const request = make(next++, client);
        const answer = await send(base, { ...request, agent });
        times.push(answer.ms);
        statuses[answer.status] = (statuses[answer.status] ?? 0) + 1;
        if (answer.error) errors[answer.error] = (errors[answer.error] ?? 0) + 1;
        onAnswer?.(answer, request, client);
      }
    }),
  );
  agent.destroy();
  const elapsed = (performance.now() - started) / 1000;
  times.sort((a, b) => a - b);
  const at = (share) => Math.round(times[Math.min(times.length - 1, Math.floor(times.length * share))] ?? 0);
  return {
    total: times.length,
    perSecond: Math.round(times.length / elapsed),
    p50: at(0.5),
    p95: at(0.95),
    p99: at(0.99),
    max: at(1),
    over: (ms) => times.filter((time) => time > ms).length,
    statuses,
    errors,
    /** Answers with a status the scenario does not expect, connection failures included. */
    unexpected: (...expected) =>
      Object.entries(statuses).reduce(
        (sum, [status, count]) => sum + (expected.includes(Number(status)) ? 0 : count),
        0,
      ),
  };
}

/** Load figures in one line, for the report. */
export const figures = (result) =>
  `${result.total} requests, ${result.perSecond}/s, p50 ${result.p50} ms, p95 ${result.p95} ms, ` +
  `p99 ${result.p99} ms, max ${result.max} ms, statuses ${JSON.stringify(result.statuses)}` +
  (Object.keys(result.errors).length ? `, errors ${JSON.stringify(result.errors)}` : "");

/** The time below which a share of them (0 to 100) falls, in whole milliseconds. */
export function percentile(times, share) {
  const sorted = times.filter((ms) => ms !== undefined).sort((a, b) => a - b);
  return Math.round(sorted[Math.min(sorted.length - 1, Math.floor((sorted.length * share) / 100))] ?? 0);
}
