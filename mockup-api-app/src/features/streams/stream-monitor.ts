import { useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";

import { streamKeys } from "./api";
import { LIVE_MONITOR } from "./live-mode";

export { LIVE_MONITOR };

/** One event as the server sent it, as the console's monitor reports it. */
export interface MonitorFrame {
  seq: number;
  at: string;
  /** The source that sent it; null for streams without sources. */
  source: string | null;
  /** What its type field says; null when the stream has one kind of event. */
  type: string | null;
  /** The text sent, exactly: broken JSON, missing fields and all. */
  data: string;
  /** The pieces it went out in, when split. */
  parts: string[] | null;
  /** The chaos that touched it, if any. */
  chaos: string | null;
  detail: string | null;
  /** Sent by hand. */
  manual: boolean;
}

/** A stream's counts as of the last second. */
export interface MonitorMetrics {
  status: "RUNNING" | "PAUSED";
  clients: number;
  /** Events sent in the last second. */
  perSecond: number;
  /** Events sent in the last minute. */
  eventsPerMinute: number;
  eventsToday: number;
  /** The chart's new point: the charted field's average, or the count; null when none came. */
  point: number | null;
}

interface Snapshot {
  events: MonitorFrame[];
  recent: number[];
  clients: number;
  eventsToday: number;
  status: "RUNNING" | "PAUSED";
}

type Listener = {
  snapshot?: (snapshot: Snapshot) => void;
  events?: (frames: MonitorFrame[], skipped: number) => void;
  metrics?: (metrics: MonitorMetrics) => void;
};

interface Channel {
  source: EventSource;
  listeners: Set<Listener>;
  last: { snapshot?: Snapshot; metrics?: MonitorMetrics };
}

/** One connection per address, shared by everything on the page that watches it. */
const channels = new Map<string, Channel>();

const parse = (text: string): unknown => {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
};

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null && !Array.isArray(value);

const isNumbers = (value: unknown): value is number[] =>
  Array.isArray(value) && value.every((item) => typeof item === "number");

const isStatus = (value: unknown): value is MonitorMetrics["status"] =>
  value === "RUNNING" || value === "PAUSED";

const textOrNull = (value: unknown): value is string | null =>
  value === null || typeof value === "string";

function isFrame(value: unknown): value is MonitorFrame {
  return (
    isObject(value) &&
    typeof value.seq === "number" &&
    typeof value.at === "string" &&
    textOrNull(value.source) &&
    textOrNull(value.type) &&
    typeof value.data === "string" &&
    (value.parts === null ||
      (Array.isArray(value.parts) && value.parts.every((part) => typeof part === "string"))) &&
    textOrNull(value.chaos) &&
    textOrNull(value.detail) &&
    typeof value.manual === "boolean"
  );
}

const isFrames = (value: unknown): value is MonitorFrame[] =>
  Array.isArray(value) && value.every(isFrame);

function isMetrics(value: unknown): value is MonitorMetrics {
  return (
    isObject(value) &&
    isStatus(value.status) &&
    typeof value.clients === "number" &&
    typeof value.perSecond === "number" &&
    typeof value.eventsPerMinute === "number" &&
    typeof value.eventsToday === "number" &&
    (value.point === null || typeof value.point === "number")
  );
}

function isSnapshot(value: unknown): value is Snapshot {
  return (
    isObject(value) &&
    isFrames(value.events) &&
    isNumbers(value.recent) &&
    typeof value.clients === "number" &&
    typeof value.eventsToday === "number" &&
    isStatus(value.status)
  );
}

function open(url: string): Channel {
  const source = new EventSource(url);
  const channel: Channel = { source, listeners: new Set(), last: {} };
  source.addEventListener("snapshot", (event) => {
    const data = parse(event.data);
    if (!isSnapshot(data)) return;
    channel.last.snapshot = data;
    channel.listeners.forEach((listener) => listener.snapshot?.(data));
  });
  source.addEventListener("events", (event) => {
    const data = parse(event.data);
    if (!isObject(data) || !isFrames(data.events)) return;
    const frames = data.events;
    const skipped = typeof data.skipped === "number" ? data.skipped : 0;
    channel.listeners.forEach((listener) => listener.events?.(frames, skipped));
  });
  source.addEventListener("metrics", (event) => {
    const data = parse(event.data);
    if (!isMetrics(data)) return;
    channel.last.metrics = data;
    channel.listeners.forEach((listener) => listener.metrics?.(data));
  });
  return channel;
}

/** Listens to a monitor address; the connection closes when its last listener leaves. */
function watch(url: string, listener: Listener) {
  let channel = channels.get(url);
  if (!channel) {
    channel = open(url);
    channels.set(url, channel);
  }
  channel.listeners.add(listener);
  // A late listener starts from what the others already have.
  if (channel.last.snapshot) listener.snapshot?.(channel.last.snapshot);
  if (channel.last.metrics) listener.metrics?.(channel.last.metrics);
  const own = channel;
  return () => {
    own.listeners.delete(listener);
    if (own.listeners.size === 0) {
      own.source.close();
      channels.delete(url);
    }
  };
}

const streamUrl = (projectId: string, streamId: string) =>
  `/api/projects/${projectId}/streams/${streamId}/monitor`;

/** Points a chart keeps, as the server does. */
const CHART_POINTS = 40;
/** Seconds of rate the bars keep. */
const RATE_POINTS = 30;

export interface StreamLive {
  /** The chart as the server has it, oldest first, moving each second. */
  recent: number[];
  /** Events a second, the last ones, oldest first. */
  rates: number[];
  metrics: MonitorMetrics | null;
}

/**
 * What a stream sends, from the server, for its charts and counts. Disabled (with the mocks), it
 * returns null and nothing connects.
 */
export function useStreamLive(
  projectId: string,
  streamId: string,
  enabled = LIVE_MONITOR,
): StreamLive | null {
  const [live, setLive] = useState<StreamLive | null>(null);
  useEffect(() => {
    if (!enabled) return undefined;
    return watch(streamUrl(projectId, streamId), {
      snapshot: (snapshot) =>
        setLive((current) => ({
          recent: snapshot.recent,
          rates: current?.rates ?? [],
          metrics: current?.metrics ?? {
            status: snapshot.status,
            clients: snapshot.clients,
            perSecond: 0,
            eventsPerMinute: 0,
            eventsToday: snapshot.eventsToday,
            point: null,
          },
        })),
      metrics: (metrics) =>
        setLive((current) => {
          const chart = current?.recent ?? [];
          return {
            recent: metrics.point === null ? chart : [...chart, metrics.point].slice(-CHART_POINTS),
            rates: [...(current?.rates ?? []), metrics.perSecond].slice(-RATE_POINTS),
            metrics,
          };
        }),
    });
  }, [projectId, streamId, enabled]);
  return enabled ? live : null;
}

/**
 * The events a stream sends, from the server: the last ones on connecting, then each batch as it
 * comes, with how many were left out of it. Nothing happens while disabled.
 */
export function useStreamEvents(
  projectId: string,
  streamId: string,
  onEvents: (frames: MonitorFrame[], skipped: number) => void,
  enabled = LIVE_MONITOR,
) {
  const latest = useRef(onEvents);
  useEffect(() => {
    latest.current = onEvents;
  });
  useEffect(() => {
    if (!enabled) return undefined;
    return watch(streamUrl(projectId, streamId), {
      snapshot: (snapshot) => latest.current(snapshot.events, 0),
      events: (frames, skipped) => latest.current(frames, skipped),
    });
  }, [projectId, streamId, enabled]);
}

/** Every stream of a project as of the last second, by id; empty until the first second. */
export function useStreamsLive(projectId: string, enabled = LIVE_MONITOR) {
  const [streams, setStreams] = useState<Record<string, MonitorMetrics & { chart: number[] }>>({});
  useEffect(() => {
    if (!enabled) return undefined;
    const source = new EventSource(`/api/projects/${projectId}/streams/monitor`);
    source.addEventListener("metrics", (event) => {
      const data = parse(event.data);
      if (!isObject(data) || !isObject(data.streams)) return;
      const counts = Object.entries(data.streams).filter(
        (entry): entry is [string, MonitorMetrics] => isMetrics(entry[1]),
      );
      setStreams((current) =>
        Object.fromEntries(
          counts.map(([id, metrics]) => {
            const chart = current[id]?.chart ?? [];
            return [
              id,
              {
                ...metrics,
                chart:
                  metrics.point === null ? chart : [...chart, metrics.point].slice(-CHART_POINTS),
              },
            ];
          }),
        ),
      );
    });
    return () => source.close();
  }, [projectId, enabled]);
  return streams;
}

/** A chart that starts from what was saved and goes on with what the server counts. */
export function chartFrom(saved: number[], live: number[]): number[] {
  if (live.length >= CHART_POINTS) return live.slice(-CHART_POINTS);
  return [...saved, ...live].slice(-CHART_POINTS);
}

/** An event's text as an object, for showing; broken JSON keeps its text. */
export function bodyOf(frame: MonitorFrame): Record<string, unknown> {
  const parsed = parse(frame.data);
  return isObject(parsed) ? parsed : { _raw: frame.data };
}

/**
 * Fetches the streams again when one changed status on its own, as when it reaches its stop or
 * the end of its replay, so the page shows it paused.
 */
export function useStatusFollowsLive(
  projectId: string,
  streams: readonly { id: string; status: string }[] | undefined,
  live: Record<string, MonitorMetrics>,
) {
  const queryClient = useQueryClient();
  const differs = (streams ?? []).some(
    (stream) => live[stream.id] !== undefined && live[stream.id]?.status !== stream.status,
  );
  useEffect(() => {
    if (differs) void queryClient.invalidateQueries({ queryKey: streamKeys.list(projectId) });
  }, [differs, projectId, queryClient]);
}
