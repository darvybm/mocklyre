import { describe, expect, it } from "vitest";

import { hasPage, PAGES } from "./pages";

describe("documentation portal", () => {
  it("has a file for every page the menu lists", () => {
    expect(PAGES.filter((page) => !hasPage(page)).map((page) => page.path)).toEqual([]);
  });

  it("gives every page its own address", () => {
    expect(new Set(PAGES.map((page) => page.path)).size).toBe(PAGES.length);
  });
});
