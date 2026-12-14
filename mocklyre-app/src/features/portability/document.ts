import { stringify as stringifyYaml } from "yaml";

import type { Schemas } from "@/lib/api/client";

/*
 * The Mocklyre document: one format to export and import every piece of a project, or the whole
 * of it, as JSON or YAML. Pieces point to each other by path or name, never by id, so a document
 * from one project works in another; secrets are never written.
 *
 *   mocklyre: 1
 *   kind: resource
 *   spec: { name: Capturas, basePath: /captures, fields: [...] }
 *   records: [...]
 */

export type PortableKind = Schemas["PortableKind"];
export type PortableFormat = Schemas["PortableFormat"];

/**
 * Writes a document as pretty JSON or as YAML. An object used twice is written twice, not as an
 * anchor and an alias: the document is read and edited by people.
 */
export function serializeDocument(document: unknown, format: PortableFormat) {
  return format === "JSON"
    ? `${JSON.stringify(document, null, 2)}\n`
    : stringifyYaml(document, { lineWidth: 0, aliasDuplicateObjects: false });
}

/** A file name from a piece's name: "Capturas" gives "capturas.mocklyre.yaml". */
export function fileNameOf(name: string, format: PortableFormat, standard = "mocklyre") {
  const base =
    name
      .normalize("NFD")
      .replaceAll(/\p{Diacritic}/gu, "")
      .toLowerCase()
      .replaceAll(/[^a-z0-9]+/g, "-")
      .replaceAll(/^-+|-+$/g, "") || "mocklyre";
  return `${base}.${standard}.${format === "JSON" ? "json" : "yaml"}`;
}

const indentOf = (line: string) => line.length - line.trimStart().length;

/**
 * Where each resource's records sit in a serialized document, JSON or YAML, so a preview can show
 * them folded: from the end of the `records` line to the end of the list.
 */
export function recordsRanges(text: string): { from: number; to: number; count: number }[] {
  const lines = text.split("\n");
  const starts: number[] = [];
  let offset = 0;
  for (const line of lines) {
    starts.push(offset);
    offset += line.length + 1;
  }
  const ranges: { from: number; to: number; count: number }[] = [];
  lines.forEach((line, index) => {
    const json = /^\s*"records": \[$/.test(line);
    const yaml = /^\s*records:\s*$/.test(line);
    if (!json && !yaml) return;
    const indent = indentOf(line);
    let last = index;
    let count = 0;
    for (let next = index + 1; next < lines.length; next += 1) {
      const current = lines[next] ?? "";
      if (json) {
        if (indentOf(current) === indent && current.trim().startsWith("]")) {
          // Up to the closing bracket, which stays visible.
          ranges.push({
            from: (starts[index] ?? 0) + line.length,
            to: (starts[next] ?? 0) + indent,
            count,
          });
          return;
        }
        if (indentOf(current) === indent + 2 && current.trim().startsWith("{")) count += 1;
        continue;
      }
      const inside =
        current.trim() === "" ||
        indentOf(current) > indent ||
        (indentOf(current) === indent && current.trimStart().startsWith("- "));
      if (!inside) break;
      if (current.trim() !== "") last = next;
      const item = current.trimStart().startsWith("- ") || current.trim() === "-";
      if (item && indentOf(current) <= indent + 2) count += 1;
    }
    if (yaml && last > index) {
      ranges.push({
        from: (starts[index] ?? 0) + line.length,
        to: (starts[last] ?? 0) + (lines[last] ?? "").length,
        count,
      });
    }
  });
  return ranges;
}
