import { withoutVariables } from "@/features/endpoints/editor/template-variables";
import type { Schemas } from "@/lib/api/client";

export type ListFormat = Schemas["ListFormat"];
export type PaginationStyle = ListFormat["paginationStyle"];

export const PAGINATION_STYLES: readonly PaginationStyle[] = ["PAGE", "OFFSET", "CURSOR"];

/** The query parameters a paging style reads when the resource does not rename them. */
export function defaultParams(style: PaginationStyle): { start: string; size: string } {
  switch (style) {
    case "OFFSET":
      return { start: "offset", size: "limit" };
    case "CURSOR":
      return { start: "cursor", size: "limit" };
    default:
      return { start: "page", size: "size" };
  }
}

/** The parameters a format reads: its own names, or the style's. */
export function paramsOf(format: ListFormat): { start: string; size: string } {
  const defaults = defaultParams(format.paginationStyle);
  return {
    start: format.startParam?.trim() || defaults.start,
    size: format.sizeParam?.trim() || defaults.size,
  };
}

/** The values a list body can show, besides {{items}}; those of other styles are null. */
export const LIST_VALUES = [
  "total",
  "page",
  "size",
  "totalPages",
  "offset",
  "limit",
  "nextCursor",
] as const;
export type ListValue = (typeof LIST_VALUES)[number];

/** The values of each style, in the order they are suggested. */
export const VALUES_OF: Record<PaginationStyle, readonly ListValue[]> = {
  PAGE: ["page", "size", "total", "totalPages"],
  OFFSET: ["offset", "limit", "total"],
  CURSOR: ["nextCursor", "limit"],
};

/** A body around the records to start from, with the style's values. */
export function suggestedEnvelope(style: PaginationStyle): string {
  const values = VALUES_OF[style].map((name) => `    "${name}": {{${name}}}`).join(",\n");
  return `{\n  "data": {{items}},\n  "paging": {\n${values}\n  }\n}`;
}

/** Example values of a page, as a list of the resource would answer them. */
export function sampleValues(
  style: PaginationStyle,
  pageSize: number,
  total: number,
): Record<ListValue, unknown> {
  return {
    total: style === "CURSOR" ? null : total,
    page: style === "PAGE" ? 1 : null,
    size: style === "PAGE" ? pageSize : null,
    totalPages: style === "PAGE" ? Math.max(1, Math.ceil(total / pageSize)) : null,
    offset: style === "OFFSET" ? 0 : null,
    limit: style === "PAGE" ? null : pageSize,
    nextCursor: style === "CURSOR" ? "eyJvZmZzZXQiOjIwfQ" : null,
  };
}

const PARAM = /^[A-Za-z_][A-Za-z0-9_.[\]-]*$/;

/** Whether a renamed query parameter is a name the server accepts. */
export const validParam = (name: string | null | undefined) =>
  !name?.trim() || PARAM.test(name.trim());

/** Whether a template reads as JSON once its variables are values. */
export function templateIsJson(template: string): boolean {
  try {
    JSON.parse(withoutVariables(template));
    return true;
  } catch {
    return false;
  }
}

/** What is wrong with a format, if anything: a parameter name or its body. */
export function formatProblem(format: ListFormat | null): "param" | "envelope" | null {
  if (!format) return null;
  if (!validParam(format.startParam) || !validParam(format.sizeParam)) return "param";
  const { start, size } = paramsOf(format);
  if (start === size) return "param";
  if (format.envelope && !templateIsJson(format.envelope)) return "envelope";
  return null;
}

/** The value at a dotted path such as "item.name" or "items[0]", or undefined. */
function valueAt(values: Record<string, unknown>, name: string): unknown {
  const steps = name.match(/[^.[\]]+/g) ?? [];
  let current: unknown = values;
  for (const step of steps) {
    if (current === null || typeof current !== "object") return undefined;
    current = Reflect.get(current, step);
  }
  return current;
}

/**
 * A template with its variables filled in from the values given, as the server fills them: in a
 * string a value goes as text, elsewhere as JSON. A variable it has no value for stays as written.
 */
export function renderTemplate(template: string, values: Record<string, unknown>): string {
  let out = "";
  let inString = false;
  for (let i = 0; i < template.length; i++) {
    const c = template[i];
    if (c === "{" && template.startsWith("{{", i)) {
      const end = template.indexOf("}}", i + 2);
      const name = end < 0 ? "" : template.slice(i + 2, end).trim();
      const root = name.split(/[.[]/)[0] ?? "";
      if (name && !name.includes("\n") && root in values) {
        const value = valueAt(values, name);
        out += inString
          ? JSON.stringify(typeof value === "string" ? value : JSON.stringify(value ?? null)).slice(
              1,
              -1,
            )
          : JSON.stringify(value ?? null);
        i = end + 1;
        continue;
      }
    }
    if (c === "\\" && inString) {
      out += c + (template[i + 1] ?? "");
      i++;
      continue;
    }
    if (c === '"') inString = !inString;
    out += c;
  }
  return out;
}

/** A rendered template, indented when it is JSON. */
export function pretty(text: string): string {
  try {
    return JSON.stringify(JSON.parse(text), null, 2);
  } catch {
    return text;
  }
}
