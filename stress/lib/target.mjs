// The server under stress. Started by Docker, it can be looked into: its log, its database and
// what it uses. Reached by --url only, the checks that need that are skipped.

import { execFile, spawn } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { promisify } from "node:util";

import { send, sleep } from "./http.mjs";

const run = promisify(execFile);
const FILE = join(dirname(fileURLToPath(import.meta.url)), "../compose.yaml");
const COMPOSE = ["compose", "-f", FILE];
// Said once per class when the server first uses it, whatever the load.
const NOISE = /CascadingMetaDataBuilder|SpringDocAppInitializer/;
const BIG = { maxBuffer: 256 * 1024 * 1024 };

export class DockerTarget {
  inspectable = true;
  password = process.env.STRESS_ADMIN_PASSWORD ?? "stress-admin-1";
  base = `http://127.0.0.1:${process.env.STRESS_PORT ?? 8099}`;
  #container;

  async start() {
    // A database left by an interrupted run would change the results.
    await this.stop();
    await new Promise((resolve, reject) => {
      const up = spawn("docker", [...COMPOSE, "up", "-d", "--build"], { stdio: ["ignore", "ignore", "pipe"] });
      let output = "";
      up.stderr.on("data", (chunk) => (output = (output + chunk).slice(-4000)));
      up.on("close", (code) => (code === 0 ? resolve() : reject(new Error(output))));
    });
    this.#container = (await run("docker", [...COMPOSE, "ps", "-q", "mocklyre"])).stdout.trim();
    await waitFor(this.base);
  }

  async stop() {
    await run("docker", [...COMPOSE, "down", "-v", "--remove-orphans"], BIG);
  }

  async sql(query) {
    const { stdout } = await run(
      "docker",
      [...COMPOSE, "exec", "-T", "postgres", "psql", "-U", "mocklyre", "-d", "mocklyre", "-Atc", query],
      BIG,
    );
    return stdout.trim();
  }

  async deadlocks() {
    return Number(await this.sql("SELECT deadlocks FROM pg_stat_database WHERE datname = 'mocklyre'"));
  }

  /** The warnings and errors the server logged since a moment, how many times each. */
  async problems(since) {
    const { stdout, stderr } = await run(
      "docker",
      ["logs", "--since", since.toISOString(), this.#container],
      BIG,
    );
    const found = new Map();
    for (const line of (stdout + stderr).split("\n")) {
      const match = /^\S+\s+(WARN|ERROR) .*?\] (\S+)\s+: (.*)$/.exec(line);
      if (!match || NOISE.test(match[2])) continue;
      // Ids change on every line; without them the same problem counts as one.
      const text = match[3]
        .replace(/[0-9a-f]{8}-[0-9a-f-]{27}/g, "<id>")
        .replace(/traceId=\w+/g, "traceId=<id>")
        .replace(/\/m\/\w+/g, "/m/<project>")
        .slice(0, 200);
      const key = `${match[1]} ${match[2].split(".").pop()}: ${text}`;
      found.set(key, (found.get(key) ?? 0) + 1);
    }
    return [...found].map(([text, count]) => ({ text, count })).sort((a, b) => b.count - a.count);
  }

  async state() {
    const { stdout } = await run("docker", ["inspect", "-f", "{{json .State}}", this.#container]);
    const state = JSON.parse(stdout);
    return { startedAt: state.StartedAt, running: state.Running, killed: state.OOMKilled };
  }

  /** The container's memory now, in MiB. */
  async memory() {
    const { stdout } = await run("docker", ["stats", "--no-stream", "--format", "{{.MemUsage}}", this.#container]);
    const [, amount, unit] = /^([\d.]+)(\w+)/.exec(stdout);
    return Math.round(Number(amount) * ({ GiB: 1024, MiB: 1, KiB: 1 / 1024 }[unit] ?? 0));
  }
}

export class UrlTarget {
  inspectable = false;

  constructor(base) {
    this.base = base;
    this.password = process.env.STRESS_ADMIN_PASSWORD;
    if (!this.password) throw new Error("Set STRESS_ADMIN_PASSWORD to the admin's password");
  }

  start() {
    return waitFor(this.base);
  }

  async stop() {}
}

async function waitFor(base) {
  for (let i = 0; i < 180; i++) {
    if ((await send(base, { path: "/v3/api-docs", timeoutMs: 5000 })).status === 200) return;
    await sleep(1000);
  }
  throw new Error(`Nothing answers at ${base}`);
}
