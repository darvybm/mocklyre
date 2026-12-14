import { describe, expect, it } from "vitest";

import { bodyOf, chartFrom, type MonitorFrame } from "./stream-monitor";

const frame = (data: string): MonitorFrame => ({
  seq: 1,
  at: "2026-01-01T00:00:00Z",
  source: null,
  type: null,
  data,
  parts: null,
  chaos: null,
  detail: null,
  manual: false,
});

describe("chartFrom", () => {
  it("goes on from what was saved until the server has a whole chart", () => {
    const saved = Array.from({ length: 40 }, (_, index) => index);
    expect(chartFrom(saved, [100, 101])).toEqual([...saved.slice(2), 100, 101]);
    const live = Array.from({ length: 45 }, (_, index) => index * 2);
    expect(chartFrom(saved, live)).toEqual(live.slice(-40));
  });
});

describe("bodyOf", () => {
  it("reads the event sent, and keeps broken JSON as text", () => {
    expect(bodyOf(frame('{"temp":21}'))).toEqual({ temp: 21 });
    expect(bodyOf(frame('{"temp":'))).toEqual({ _raw: '{"temp":' });
  });
});
