import { Dialog } from "radix-ui";
import { useEffect, useMemo, useState } from "react";
import { useNavigate } from "react-router";

import { IconSearch } from "@/components/icons";
import { cn } from "@/lib/cn";

import { onOpenDocsSearch } from "./search-events";
import { slugify } from "./slug";
import type { DocsPageEntry } from "./pages";
import { loadSources } from "./pages";

interface Entry {
  page: DocsPageEntry;
  /** A heading of the page, or none for the page itself. */
  heading?: string;
  /** Lowercase, accentless text to match against. */
  haystack: string;
}

const plain = (text: string) => text.normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase();

/**
 * One entry per page and per heading, each with the text under it, so a search lands on the part
 * of the page that talks about it. Built from the pages' sources, which are small.
 */
function index(sources: { page: DocsPageEntry; text: string }[]): Entry[] {
  return sources.flatMap(({ page, text }) => {
    const parts = text.split(/^#{2,3} /m);
    const [intro = "", ...sections] = parts;
    return [
      { page, haystack: plain(`${page.title} ${page.parentTitle ?? page.sectionTitle} ${intro}`) },
      ...sections.map((section) => {
        const [heading = "", ...body] = section.split("\n");
        return { page, heading: heading.trim(), haystack: plain(`${heading} ${body.join(" ")}`) };
      }),
    ];
  });
}

/**
 * The portal's search: a button in the header (and Ctrl K or ⌘ K) opens a dialog that finds
 * pages and their sections by words, every word having to appear. Titles rank first.
 */
export function DocsSearch() {
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [entries, setEntries] = useState<Entry[]>([]);
  const [selected, setSelected] = useState(0);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "k") {
        event.preventDefault();
        setOpen(true);
      }
    };
    window.addEventListener("keydown", onKey);
    const stopListening = onOpenDocsSearch(() => setOpen(true));
    return () => {
      window.removeEventListener("keydown", onKey);
      stopListening();
    };
  }, []);

  // The sources load the first time the search opens, not with the portal.
  useEffect(() => {
    if (open && entries.length === 0)
      void loadSources().then((sources) => setEntries(index(sources)));
  }, [open, entries.length]);

  const results = useMemo(() => {
    const words = plain(query).split(/\s+/).filter(Boolean);
    if (words.length === 0) return [];
    return entries
      .filter((entry) => words.every((word) => entry.haystack.includes(word)))
      .map((entry) => {
        const title = plain(entry.heading ?? entry.page.title);
        return { entry, score: words.filter((word) => title.includes(word)).length };
      })
      .toSorted((a, b) => b.score - a.score)
      .slice(0, 12)
      .map(({ entry }) => entry);
  }, [entries, query]);

  const go = (entry: Entry) => {
    setOpen(false);
    setQuery("");
    void navigate(entry.heading ? `${entry.page.path}#${slugify(entry.heading)}` : entry.page.path);
  };

  return (
    <Dialog.Root open={open} onOpenChange={setOpen}>
      <Dialog.Trigger asChild>
        <button
          type="button"
          className="flex h-9 items-center gap-2 rounded-full bg-subtle pr-2 pl-3 text-sm text-fg-muted transition-colors hover:text-fg sm:w-56"
        >
          <IconSearch className="size-4" aria-hidden />
          <span className="hidden flex-1 text-left sm:block">Buscar</span>
          <span className="sr-only sm:hidden">Buscar</span>
          <kbd className="hidden rounded-md bg-surface px-1.5 py-0.5 font-mono text-[11px] text-fg-subtle sm:block">
            Ctrl K
          </kbd>
        </button>
      </Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-50 bg-overlay data-[state=open]:animate-fade-in" />
        <Dialog.Content
          aria-describedby={undefined}
          className="fixed top-[12dvh] left-1/2 z-50 w-[calc(100vw-2rem)] max-w-xl -translate-x-1/2 overflow-hidden rounded-2xl bg-surface shadow-overlay data-[state=open]:animate-pop-in"
        >
          <Dialog.Title className="sr-only">Buscar en la documentación</Dialog.Title>
          <div className="flex items-center gap-3 border-b border-line px-4">
            <IconSearch className="size-[18px] text-fg-subtle" aria-hidden />
            <input
              value={query}
              onChange={(event) => {
                setQuery(event.target.value);
                setSelected(0);
              }}
              onKeyDown={(event) => {
                if (event.key === "ArrowDown") {
                  event.preventDefault();
                  setSelected((i) => Math.min(i + 1, results.length - 1));
                } else if (event.key === "ArrowUp") {
                  event.preventDefault();
                  setSelected((i) => Math.max(i - 1, 0));
                } else if (event.key === "Enter" && results[selected]) {
                  go(results[selected]);
                }
              }}
              placeholder="Buscar en la documentación"
              aria-label="Buscar en la documentación"
              className="h-14 flex-1 bg-transparent text-[15px] text-fg outline-none placeholder:text-fg-subtle"
            />
          </div>
          <ul className="max-h-[50dvh] overflow-y-auto p-2">
            {query.trim() && results.length === 0 && (
              <li className="px-3 py-8 text-center text-sm text-fg-muted">
                Nada coincide con «{query.trim()}».
              </li>
            )}
            {results.map((entry, i) => (
              <li key={`${entry.page.path}${entry.heading ?? ""}`}>
                <button
                  type="button"
                  onClick={() => go(entry)}
                  onMouseEnter={() => setSelected(i)}
                  aria-current={i === selected ? "true" : undefined}
                  className={cn(
                    "flex w-full flex-col items-start gap-0.5 rounded-lg px-3 py-2.5 text-left",
                    i === selected && "bg-subtle",
                  )}
                >
                  <span className="text-[14.5px] font-medium text-fg">
                    {entry.heading ?? entry.page.title}
                  </span>
                  <span className="text-[12.5px] text-fg-subtle">
                    {entry.heading
                      ? `${entry.page.parentTitle ?? entry.page.sectionTitle}, ${entry.page.title}`
                      : (entry.page.parentTitle ?? entry.page.sectionTitle)}
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
