// Runs the stress scenarios against a Mocklyre server of their own and writes a report.
//
// Usage: node stress/run.mjs [scenario...] [--list] [--heavy] [--repeat n]
//          [--keep] [--url http://host:port]
//
// Exit code: 0 when every guarantee held, 1 when one did not, 2 when the run could not be done.

import { mkdirSync, readdirSync, writeFileSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";
import { parseArgs } from "node:util";

import { Api } from "./lib/api.mjs";
import { load, send, sleep } from "./lib/http.mjs";
import { DockerTarget, UrlTarget } from "./lib/target.mjs";

const HERE = dirname(fileURLToPath(import.meta.url));
const { values: options, positionals: wanted } = parseArgs({
  allowPositionals: true,
  options: {
    list: { type: "boolean" },
    heavy: { type: "boolean" },
    keep: { type: "boolean" },
    url: { type: "string" },
    repeat: { type: "string", default: "1" },
  },
});

const scenarios = [];
for (const file of readdirSync(join(HERE, "scenarios")).sort()) {
  const module = await import(join(HERE, "scenarios", file));
  scenarios.push({ name: file.replace(/\.mjs$/, ""), ...module });
}
if (options.list) {
  for (const { name, about } of scenarios) console.log(`${name.padEnd(22)} ${about}`);
  process.exit(0);
}
const unknown = wanted.filter((name) => !scenarios.some((scenario) => scenario.name === name));
if (unknown.length) {
  console.error(`No scenario named ${unknown.join(", ")}. See --list.`);
  process.exit(2);
}
const chosen = wanted.length ? scenarios.filter(({ name }) => wanted.includes(name)) : scenarios;

/** Runs one scenario and the checks every one of them has to pass. */
async function runScenario(scenario, target, api) {
  const checks = [];
  const notes = [];
  const check = (guarantee, ok, detail = "") => checks.push({ guarantee, ok: Boolean(ok), detail });
  const since = new Date();
  const before = target.inspectable && { ...(await target.state()), deadlocks: await target.deadlocks() };
  let peak = 0;
  let sampling = target.inspectable;
  const sampler = (async () => {
    while (sampling) {
      peak = Math.max(peak, await target.memory().catch(() => 0));
      await sleep(1000);
    }
  })();

  const project = await api.project(`stress ${scenario.name}`);
  try {
    await scenario.run({
      project,
      api,
      target,
      check,
      note: (text) => notes.push(text),
      pick: (normal, heavy) => (options.heavy ? heavy : normal),
      load: (what) => load(target.base, what),
      send: (what) => send(target.base, what),
    });
  } catch (error) {
    check("the scenario runs to its end", false, error.message);
  }
  // Recording and deliveries go on after the answers; let them finish so their errors count here.
  await sleep(2000);
  sampling = false;
  await sampler;

  let problems = [];
  if (target.inspectable) {
    const after = await target.state();
    check(
      "the server stays up",
      after.running && after.startedAt === before.startedAt && !after.killed,
      after.killed ? "killed for lack of memory" : "",
    );
    const deadlocks = (await target.deadlocks()) - before.deadlocks;
    check("the database has no deadlocks", deadlocks === 0, deadlocks ? `${deadlocks} deadlocks` : "");
    problems = await target.problems(since);
    const total = problems.reduce((sum, { count }) => sum + count, 0);
    check("the server logs no warnings or errors", total === 0, total ? `${total} lines, see below` : "");
    notes.push(`peak memory ${peak} MiB`);
  }
  await project.remove().catch(() => {});
  return { scenario, checks, notes, problems };
}

function print({ scenario, checks, notes, problems }) {
  console.log(`\n${checks.every(({ ok }) => ok) ? "PASS" : "FAIL"}  ${scenario.name}: ${scenario.about}`);
  for (const { guarantee, ok, detail } of checks) {
    console.log(`  ${ok ? "ok  " : "FAIL"}  ${guarantee}${detail ? ` (${detail})` : ""}`);
  }
  for (const note of notes) console.log(`        ${note}`);
  for (const { text, count } of problems.slice(0, 5)) console.log(`        ${count}x ${text}`);
}

function report(results, started) {
  const failed = results.filter(({ checks }) => checks.some(({ ok }) => !ok));
  const lines = [
    `# Stress run of ${started.toISOString().slice(0, 16).replace("T", " ")} UTC${options.heavy ? ", heavy" : ""}`,
    "",
    `${results.length - failed.length} of ${results.length} scenarios passed.`,
  ];
  for (const { scenario, checks, notes, problems } of results) {
    lines.push("", `## ${checks.every(({ ok }) => ok) ? "PASS" : "FAIL"}: ${scenario.name}`, "", scenario.about, "");
    for (const { guarantee, ok, detail } of checks) {
      lines.push(`- [${ok ? "x" : " "}] ${guarantee}${detail ? `: ${detail}` : ""}`);
    }
    if (notes.length) lines.push("", ...notes.map((note) => `- ${note}`));
    if (problems.length) {
      lines.push("", "Server log:", "", "```text", ...problems.map(({ text, count }) => `${count}x ${text}`), "```");
    }
  }
  const folder = join(HERE, "reports");
  mkdirSync(folder, { recursive: true });
  const file = join(folder, `${started.toISOString().slice(0, 19).replaceAll(":", "-")}.md`);
  writeFileSync(file, `${lines.join("\n")}\n`);
  return file;
}

const target = options.url ? new UrlTarget(options.url) : new DockerTarget();
const started = new Date();
const results = [];
let code = 2;
try {
  console.log(options.url ? `Using ${options.url}` : "Building and starting the server under stress...");
  await target.start();
  const api = new Api(target.base);
  await api.signIn("admin", target.password);
  for (let round = 0; round < Math.max(1, Number(options.repeat)); round++) {
    for (const scenario of chosen) {
      if (scenario.needsDocker && !target.inspectable) {
        console.log(`\nSKIP  ${scenario.name}: it needs the server started by this command`);
        continue;
      }
      const result = await runScenario(scenario, target, api);
      print(result);
      results.push(result);
    }
  }
  const failed = results.filter(({ checks }) => checks.some(({ ok }) => !ok)).length;
  console.log(`\n${results.length - failed} of ${results.length} scenarios passed.`);
  console.log(`Report: ${relative(process.cwd(), report(results, started))}`);
  code = failed ? 1 : 0;
} catch (error) {
  console.error(error);
} finally {
  if (options.keep) console.log(`Left running at ${target.base}`);
  else await target.stop();
}
process.exit(code);
