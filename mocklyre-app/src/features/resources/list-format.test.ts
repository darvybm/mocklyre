import { describe, expect, it } from "vitest";

import { formatProblem, paramsOf, renderTemplate, suggestedEnvelope } from "./list-format";

describe("list formats", () => {
  it("fills a template as the server does: JSON outside strings, text inside", () => {
    const text = renderTemplate(
      '{"data": {{items}}, "hi": "Hola, {{item.name}}", "x": {{other}}}',
      {
        items: [{ id: 1 }],
        item: { name: "Ash" },
      },
    );
    expect(text).toBe('{"data": [{"id":1}], "hi": "Hola, Ash", "x": {{other}}}');
  });

  it("uses the style's parameters unless the resource renames them", () => {
    expect(paramsOf({ paginationStyle: "OFFSET" })).toEqual({ start: "offset", size: "limit" });
    expect(paramsOf({ paginationStyle: "PAGE", sizeParam: "per_page" })).toEqual({
      start: "page",
      size: "per_page",
    });
  });

  it("finds what is wrong with a format", () => {
    expect(formatProblem(null)).toBeNull();
    expect(formatProblem({ paginationStyle: "PAGE", startParam: "a b" })).toBe("param");
    expect(formatProblem({ paginationStyle: "PAGE", startParam: "size" })).toBe("param");
    expect(formatProblem({ paginationStyle: "PAGE", envelope: '{"a": {{items}' })).toBe("envelope");
    expect(
      formatProblem({ paginationStyle: "CURSOR", envelope: suggestedEnvelope("CURSOR") }),
    ).toBeNull();
  });
});
