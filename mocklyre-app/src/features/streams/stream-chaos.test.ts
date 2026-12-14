import { describe, expect, it } from "vitest";

import { alteredPercent, chaosProblems, exampleRun, type StreamChaos } from "./stream-chaos";

/** No chaos, with settings ready for when a kind is turned on. */
const NO_CHAOS: StreamChaos = {
  active: [],
  duplicatePercent: 2,
  outOfOrderPercent: 5,
  maxDelaySeconds: 10,
  missingPercent: 1,
  wrongTypePercent: 1,
  brokenJsonPercent: 1,
  splitPercent: 5,
  driftEveryMinutes: 60,
  disconnectEveryMinutes: 30,
  disconnectSeconds: 15,
  massEveryMinutes: 120,
  stallEveryMinutes: 10,
  stallSeconds: 20,
  tokenMinutes: 15,
  rejectPercent: 10,
  rejectStatus: 503,
  handshakeSeconds: 3,
};

describe("chaosProblems", () => {
  it("checks only the kinds turned on", () => {
    expect(chaosProblems({ ...NO_CHAOS, stallSeconds: 999 }).size).toBe(0);
    expect(chaosProblems({ ...NO_CHAOS, active: ["SLOW_CONSUMER"], stallSeconds: 999 })).toEqual(
      new Set(["stallSeconds"]),
    );
  });

  it("knows the statuses a refusal may answer with", () => {
    const chaos = { ...NO_CHAOS, active: ["REJECT_CONNECTIONS" as const] };
    expect(chaosProblems(chaos).size).toBe(0);
    // A status the type does not allow, as a hand-edited request could send.
    // oxlint-disable-next-line typescript/no-unsafe-type-assertion
    expect(chaosProblems({ ...chaos, rejectStatus: 500 as never })).toEqual(
      new Set(["rejectStatus"]),
    );
  });
});

describe("alteredPercent", () => {
  it("counts split events and leaves connection faults out", () => {
    expect(alteredPercent({ ...NO_CHAOS, active: ["SPLIT_MESSAGES", "MASS_DISCONNECT"] })).toBe(5);
  });
});

describe("exampleRun", () => {
  it("tells connection faults as notes and splits a split event in two", () => {
    const run = exampleRun(
      { id: "a-01", value: 3 },
      { ...NO_CHAOS, active: ["REJECT_CONNECTIONS", "SPLIT_MESSAGES", "TOKEN_EXPIRY"] },
    );
    expect(run[0]).toMatchObject({ kind: "note", note: "REJECT_CONNECTIONS" });
    expect(run.at(-1)).toMatchObject({ kind: "note", note: "TOKEN_EXPIRY" });
    const split = run.find((line) => line.kind === "event" && line.chaos === "SPLIT_MESSAGES");
    expect(split?.kind === "event" && split.parts).toHaveLength(2);
  });
});
