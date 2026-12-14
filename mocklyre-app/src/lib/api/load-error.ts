import { ApiError, NETWORK_ERROR } from "./api-error";

/**
 * Why something could not be loaded, as far as the user can act on it:
 * - `offline`: the server could not be reached; it may come back on its own.
 * - `forbidden`: the user may not see it.
 * - `gone`: it does not exist, or no longer does.
 * - `server`: the server failed (5xx).
 * - `unexpected`: anything else, such as a malformed answer or a bug.
 *
 * An ended session (401) never shows here: it signs the user out and back in (see query-client).
 */
export type LoadErrorKind = "offline" | "forbidden" | "gone" | "server" | "unexpected";

/**
 * How browsers word a request or a code chunk that never arrived: fetch rejects with a TypeError,
 * and a lazy screen whose file cannot be downloaded fails the dynamic import.
 */
const UNREACHABLE =
  /failed to fetch|networkerror|load failed|dynamically imported module|importing a module script failed/i;

export function loadErrorKind(error: unknown): LoadErrorKind {
  if (!(error instanceof ApiError)) {
    return error instanceof Error && UNREACHABLE.test(error.message) ? "offline" : "unexpected";
  }
  if (error.status === 0 || error.is(NETWORK_ERROR)) {
    return "offline";
  }
  if (error.status === 403) {
    return "forbidden";
  }
  if (error.status === 404 || error.status === 410) {
    return "gone";
  }
  return error.status >= 500 ? "server" : "unexpected";
}

/** What a user can paste in a report: what failed, where and when, with no personal data. */
export function errorReport(error: unknown, page: string, at: Date): string {
  const lines =
    error instanceof ApiError
      ? [
          `Status: ${error.status}`,
          `Type: ${error.type}`,
          `Error: ${error.detail ? `${error.title}: ${error.detail}` : error.title}`,
        ]
      : [`Error: ${error instanceof Error ? `${error.name}: ${error.message}` : String(error)}`];
  return [...lines, `Page: ${page}`, `Time: ${at.toISOString()}`].join("\n");
}
