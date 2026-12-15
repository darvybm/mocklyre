import { describe, expect, it } from "vitest";

import { searchItems, type SearchItem } from "./search-items";

const item = (title: string, detail?: string): SearchItem => ({
  id: title,
  kind: "x",
  title,
  detail,
  icon: () => null,
  to: "/",
});
const titles = (items: SearchItem[], query: string) =>
  searchItems(items, query).map((found) => found.title);

describe("searchItems", () => {
  it("finds nothing without words", () => {
    expect(titles([item("Orders")], "  ")).toEqual([]);
  });

  it("ignores case and accents", () => {
    expect(titles([item("Catálogo de Reglas")], "CATALOGO")).toEqual(["Catálogo de Reglas"]);
  });

  it("needs every word, in the title or in the detail", () => {
    const items = [item("Orders", "GET /api/orders"), item("Users", "GET /api/users")];
    expect(titles(items, "get orders")).toEqual(["Orders"]);
    expect(titles(items, "post orders")).toEqual([]);
  });

  it("puts the best titles first", () => {
    const items = [
      item("List", "GET /rules"),
      item("Overrules"),
      item("All rules"),
      item("Rules by report"),
      item("Rules"),
    ];
    expect(titles(items, "rules")).toEqual([
      "Rules",
      "Rules by report",
      "All rules",
      "Overrules",
      "List",
    ]);
  });
});
