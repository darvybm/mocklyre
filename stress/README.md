# Stress tests

Scenarios that use Mocklyre the hard way (many clients, large lists, changes at the same moment) and
check that its guarantees hold: ids do not repeat, changes are not lost, every webhook arrives. Speed
is measured too, but a scenario fails over a broken guarantee, not over a slow machine.

What they have found so far is in [docs/stress-findings.md](../docs/stress-findings.md).

## Running them

You need Docker and Node.js 24. There is nothing to install.

```bash
node stress/run.mjs                        # every scenario, about 8 minutes
node stress/run.mjs create-ids soak        # only these
node stress/run.mjs --heavy                # more clients, for longer: about 35 minutes
node stress/run.mjs soak --repeat 5        # for failures that come and go
node stress/run.mjs --list                 # what there is
```

The command builds the server from the working tree and starts it with its own database, on port 8099
(`STRESS_PORT` to change it) and with fixed CPU and memory. Everything is removed at the end; `--keep`
leaves it running to look into it. It never touches the Mocklyre of `compose.yaml`.

`--url http://host:port` uses a server already running, with its admin password in
`STRESS_ADMIN_PASSWORD`. Its log and its database cannot be read, so some checks are left out. Do not
point it at a server others are using.

Each run leaves a report in `stress/reports/`, which git ignores. The exit code is 1 when a guarantee
did not hold. CI does not run them: shared machines are too uneven and the heavy run is long.

## What every scenario checks

Besides its own guarantees, each one fails if the server restarts, runs out of memory, logs a warning
or an error, or if PostgreSQL finds a deadlock.

## Adding one

A file in `scenarios/` is a scenario, named after the file:

```js
export const about = "What has to hold, in one sentence.";
export const needsDocker = true; // only when it uses target.sql, or the server has to reach us

export async function run({ project, api, target, load, send, check, note, pick }) {
  await project.endpoint("GET", "/ping");
  const result = await load({
    clients: pick(20, 200), // normal, heavy
    seconds: 10,
    make: (i) => ({ path: `${project.mock}/ping` }),
  });
  check("every request is answered", result.unexpected(200) === 0);
}
```

`project` is a new one, deleted afterwards. A client sends a request, waits for its answer and sends
the next at once, so 20 clients are far more load than 20 people.

Before writing a failure down, make sure it is the server's: run it again, look at the server log in
the report, and check that the runner itself is not the one out of CPU.

## Recording what they find

Add it to [docs/stress-findings.md](../docs/stress-findings.md) with what is seen, why it happens, the
scenario that repeats it and its state. Once fixed, run the scenario again and note the result.
