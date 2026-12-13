import type { EndpointSummary } from "./api";

/** A collection as the list shows it: its name and how many endpoints it groups. */
export interface CollectionCount {
  name: string;
  count: number;
}

/** "/pokemon/{id}/evolutions" belongs to the "/pokemon" resource. */
export const resourceOf = (path: string) => `/${path.split("/")[1] ?? ""}`;

/** The collections of these endpoints, by name. */
export function collectionsOf(endpoints: readonly EndpointSummary[]): CollectionCount[] {
  const counts = new Map<string, number>();
  for (const endpoint of endpoints) {
    if (endpoint.collection) {
      counts.set(endpoint.collection, (counts.get(endpoint.collection) ?? 0) + 1);
    }
  }
  return [...counts]
    .map(([name, count]) => ({ name, count }))
    .toSorted((a, b) => a.name.localeCompare(b.name, "es", { sensitivity: "base" }));
}

/** A group of the list: a collection, a resource path for the rest, or everything at once. */
export type EndpointGroup =
  | { kind: "collection"; name: string; items: EndpointSummary[] }
  | { kind: "resource"; name: string; items: EndpointSummary[] }
  | { kind: "all"; items: EndpointSummary[] };

/**
 * How the list groups the endpoints, already filtered and sorted: by collection first, then the
 * ones in none by their resource path. Other orders than by path read better as one list.
 */
export function groupEndpoints(
  visible: readonly EndpointSummary[],
  byPath: boolean,
): EndpointGroup[] {
  if (!byPath) return [{ kind: "all", items: [...visible] }];
  const collections = new Map<string, EndpointSummary[]>();
  const resources = new Map<string, EndpointSummary[]>();
  for (const endpoint of visible) {
    const [map, key] = endpoint.collection
      ? [collections, endpoint.collection]
      : [resources, resourceOf(endpoint.pathTemplate)];
    const items = map.get(key);
    if (items) items.push(endpoint);
    else map.set(key, [endpoint]);
  }
  return [
    ...[...collections]
      .toSorted(([a], [b]) => a.localeCompare(b, "es", { sensitivity: "base" }))
      .map(([name, items]): EndpointGroup => ({ kind: "collection", name, items })),
    ...[...resources].map(([name, items]): EndpointGroup => ({ kind: "resource", name, items })),
  ];
}
