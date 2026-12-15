import type { ComponentType, SVGProps } from "react";

export interface SearchItem {
  id: string;
  /** What it is, as shown beside it: "Stream", "Section"... */
  kind: string;
  title: string;
  /** A path or address under the title; it is searched too. */
  detail?: string;
  icon: ComponentType<SVGProps<SVGSVGElement>>;
  to: string;
}

const LIMIT = 40;

const plain = (text: string) =>
  text
    .normalize("NFD")
    .replace(/\p{Diacritic}/gu, "")
    .toLowerCase();

/** How well a title answers a search: the whole of it, its start, a word's start, or inside. */
function rank(title: string, query: string, words: string[]): number {
  if (title === query) return 4;
  if (title.startsWith(query)) return 3;
  const starts = title.split(/[^\p{L}\p{N}]+/u);
  if (words.every((word) => starts.some((start) => start.startsWith(word)))) return 2;
  return words.every((word) => title.includes(word)) ? 1 : 0;
}

/**
 * The items that hold every word of the search in their title or detail, ignoring case and
 * accents; the titles that match best go first, and equals keep their order.
 */
export function searchItems(items: SearchItem[], query: string): SearchItem[] {
  const words = plain(query).split(/\s+/).filter(Boolean);
  if (words.length === 0) return [];
  const whole = words.join(" ");
  return items
    .filter((item) => {
      const text = plain(`${item.title} ${item.detail ?? ""}`);
      return words.every((word) => text.includes(word));
    })
    .map((item) => ({ item, score: rank(plain(item.title), whole, words) }))
    .toSorted((a, b) => b.score - a.score)
    .slice(0, LIMIT)
    .map(({ item }) => item);
}
