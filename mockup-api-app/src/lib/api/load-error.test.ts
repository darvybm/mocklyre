import { describe, expect, it } from "vitest";

import { ApiError } from "./api-error";
import { errorReport, loadErrorKind } from "./load-error";

describe("loadErrorKind", () => {
  it("tells what the user can do about each failure", () => {
    expect(loadErrorKind(ApiError.network(new TypeError("Failed to fetch")))).toBe("offline");
    expect(loadErrorKind(new TypeError("Failed to fetch"))).toBe("offline");
    expect(
      loadErrorKind(new TypeError("Failed to fetch dynamically imported module: /assets/x.js")),
    ).toBe("offline");
    expect(loadErrorKind(new TypeError("Cannot read properties of undefined"))).toBe("unexpected");
    expect(loadErrorKind(new ApiError(403))).toBe("forbidden");
    expect(loadErrorKind(new ApiError(404))).toBe("gone");
    expect(loadErrorKind(new ApiError(410))).toBe("gone");
    expect(loadErrorKind(new ApiError(500))).toBe("server");
    expect(loadErrorKind(new ApiError(503))).toBe("server");
    expect(loadErrorKind(new ApiError(400))).toBe("unexpected");
    expect(loadErrorKind(new Error("boom"))).toBe("unexpected");
  });
});

describe("errorReport", () => {
  it("lists status, type, error, page and time", () => {
    const error = new ApiError(503, {
      type: "https://mockupapi.darvybm.com/problems/service-unavailable",
      title: "Service Unavailable",
      detail: "Try again later",
    });

    expect(errorReport(error, "/app/projects/1/resources", new Date("2026-12-11T10:00:00Z"))).toBe(
      [
        "Status: 503",
        "Type: service-unavailable",
        "Error: Service Unavailable: Try again later",
        "Page: /app/projects/1/resources",
        "Time: 2026-12-11T10:00:00.000Z",
      ].join("\n"),
    );
  });

  it("describes errors that did not come from the server", () => {
    expect(errorReport(new TypeError("x is undefined"), "/app", new Date(0))).toContain(
      "Error: TypeError: x is undefined",
    );
  });
});
