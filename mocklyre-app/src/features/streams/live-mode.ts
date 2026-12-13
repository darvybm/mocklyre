/**
 * Whether the console shows what the server really sends. With the mocks there is no server
 * running streams, so the charts and the feed are simulated from each stream's sample instead.
 */
export const LIVE_MONITOR =
  !(import.meta.env.DEV && import.meta.env.VITE_USE_MOCKS === "true") &&
  typeof globalThis.EventSource === "function";
