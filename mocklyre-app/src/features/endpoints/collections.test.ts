import { describe, expect, it } from "vitest";

import type { EndpointSummary } from "./api";
import { collectionsOf, groupEndpoints } from "./collections";

const endpoint = (pathTemplate: string, collection: string | null): EndpointSummary => ({
  id: pathTemplate,
  name: pathTemplate,
  method: "GET",
  pathTemplate,
  enabled: true,
  expiresAt: null,
  responseCount: 1,
  collection,
  updatedAt: "2026-12-13T00:00:00Z",
});

describe("endpoint collections", () => {
  const list = [
    endpoint("/health", null),
    endpoint("/payments", "Pagos"),
    endpoint("/auth/login", "autenticación"),
    endpoint("/payments/{id}", "Pagos"),
    endpoint("/health/deep", null),
  ];

  it("counts the collections by name, ignoring case and accents in the order", () => {
    expect(collectionsOf(list)).toEqual([
      { name: "autenticación", count: 1 },
      { name: "Pagos", count: 2 },
    ]);
  });

  it("groups by collection first and the rest by resource path", () => {
    const groups = groupEndpoints(list, true);
    expect(groups.map((group) => (group.kind === "all" ? "all" : group.name))).toEqual([
      "autenticación",
      "Pagos",
      "/health",
    ]);
    expect(groups[2]?.items).toHaveLength(2);
  });

  it("keeps one list when not sorted by path", () => {
    expect(groupEndpoints(list, false)).toEqual([{ kind: "all", items: list }]);
  });
});
