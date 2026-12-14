import { MDXProvider } from "@mdx-js/react";
import { useEffect, useState } from "react";
import { Link, Navigate, useLocation, useParams } from "react-router";

import { IconArrowLeft, IconArrowRight, IconEdit } from "@/components/icons";
import { cn } from "@/lib/cn";
import { GITHUB_URL } from "@/lib/links";

import { DottedRule } from "./mdx-components";
import { mdxComponents } from "./mdx-map";
import { DocsPageContext } from "./page-context";
import type { DocsModule, DocsPageEntry } from "./pages";
import { FIRST_PAGE, findPage, loadPage, PAGES } from "./pages";

interface TocItem {
  id: string;
  text: string;
  level: 2 | 3;
}

/**
 * The page's own headings, read from the rendered article once it is in place, and the one being
 * read: the last heading that has scrolled past the top of the window.
 */
function useTableOfContents(ready: boolean) {
  const [items, setItems] = useState<TocItem[]>([]);
  const [active, setActive] = useState<string>();

  useEffect(() => {
    if (!ready) return undefined;
    const headings = [...document.querySelectorAll<HTMLElement>("article h2[id], article h3[id]")];

    const update = () => {
      let current: string | undefined;
      for (const heading of headings) {
        if (heading.getBoundingClientRect().top < 120) current = heading.id;
      }
      setActive(current ?? headings[0]?.id);
    };
    // Read after the article is painted, then follow the scroll.
    const frame = window.requestAnimationFrame(() => {
      setItems(
        headings.map((heading) => ({
          id: heading.id,
          text: heading.textContent ?? "",
          level: heading.tagName === "H2" ? 2 : 3,
        })),
      );
      update();
    });
    window.addEventListener("scroll", update, { passive: true });
    return () => {
      window.cancelAnimationFrame(frame);
      window.removeEventListener("scroll", update);
    };
  }, [ready]);

  return { items, active };
}

/** The page module for a page, loaded when it is opened; undefined while it loads. */
function usePageModule(page: DocsPageEntry | undefined) {
  const [loaded, setLoaded] = useState<{ path: string; module: DocsModule }>();

  useEffect(() => {
    if (!page) return undefined;
    let cancelled = false;
    void loadPage(page)?.then((module) => {
      if (!cancelled) setLoaded({ path: page.path, module });
    });
    return () => {
      cancelled = true;
    };
  }, [page]);

  return loaded && loaded.path === page?.path ? loaded.module : undefined;
}

/**
 * One page of the portal: its MDX content with the portal's typography, links to the previous
 * and next pages, and the table of contents on the right on wide screens.
 */
export function DocsPage() {
  const { section, page: slug, subpage } = useParams();
  const { hash } = useLocation();
  const page = findPage(section, subpage ? `${slug}/${subpage}` : slug);
  const module = usePageModule(page);
  const { items, active } = useTableOfContents(module !== undefined);

  // A new page starts at its top, or at the heading the link points to.
  useEffect(() => {
    if (!module) return;
    const target = hash ? document.getElementById(decodeURIComponent(hash.slice(1))) : null;
    if (target) target.scrollIntoView();
    else window.scrollTo(0, 0);
  }, [module, hash]);

  useEffect(() => {
    if (page) document.title = `${page.title} | Documentación de Mocklyre`;
  }, [page]);

  if (!page) return <Navigate to={FIRST_PAGE.path} replace />;

  const index = PAGES.indexOf(page);
  const previous = PAGES[index - 1];
  const next = PAGES[index + 1];
  const Content = module?.default;

  return (
    <div className="flex gap-12">
      <main className="min-w-0 flex-1 py-10 lg:py-14">
        <article className="mx-auto max-w-[760px]">
          {Content ? (
            <DocsPageContext value={{ description: module.description, connector: page.connector }}>
              <MDXProvider components={mdxComponents}>
                <Content />
              </MDXProvider>
            </DocsPageContext>
          ) : (
            <div aria-busy className="flex flex-col gap-4">
              <div className="h-10 w-2/3 animate-pulse rounded-lg bg-subtle" />
              <div className="h-4 w-full animate-pulse rounded bg-subtle" />
              <div className="h-4 w-5/6 animate-pulse rounded bg-subtle" />
            </div>
          )}

          <a
            href={`${GITHUB_URL}/edit/main/mockup-api-app/src/docs/${page.section}/${page.slug}.mdx`}
            target="_blank"
            rel="noreferrer"
            className="mt-14 inline-flex items-center gap-2 text-sm text-fg-muted transition-colors hover:text-fg"
          >
            <IconEdit className="size-4" aria-hidden />
            Mejorar esta página en GitHub
          </a>

          <DottedRule className="mt-8" />
          <nav aria-label="Páginas" className="mt-8 grid gap-8 sm:grid-cols-2">
            {previous ? <PageLink page={previous} direction="previous" /> : <span aria-hidden />}
            {next && <PageLink page={next} direction="next" />}
          </nav>
        </article>
      </main>

      {items.length > 1 && (
        <aside className="sticky top-16 hidden h-[calc(100dvh-4rem)] w-56 shrink-0 overflow-y-auto py-14 xl:block">
          <p className="mb-3 text-[13px] font-semibold text-fg">En esta página</p>
          <ul className="flex flex-col border-l border-line">
            {items.map((item) => (
              <li key={item.id}>
                <a
                  href={`#${item.id}`}
                  className={cn(
                    "-ml-px block border-l py-1 text-[13.5px] leading-snug transition-colors",
                    item.level === 3 ? "pl-6" : "pl-3.5",
                    item.id === active
                      ? "border-brand font-medium text-fg"
                      : "border-transparent text-fg-muted hover:text-fg",
                  )}
                >
                  {item.text}
                </a>
              </li>
            ))}
          </ul>
        </aside>
      )}
    </div>
  );
}

function PageLink({ page, direction }: { page: DocsPageEntry; direction: "previous" | "next" }) {
  const next = direction === "next";
  return (
    <Link
      to={page.path}
      className={cn("group flex flex-col gap-1.5", next && "items-end text-right sm:col-start-2")}
    >
      <span className="flex items-center gap-1.5 text-[13px] text-fg-subtle">
        {!next && <IconArrowLeft className="size-3.5" aria-hidden />}
        {next ? "Siguiente" : "Anterior"}
        {next && <IconArrowRight className="size-3.5" aria-hidden />}
      </span>
      <span className="text-lg font-semibold tracking-[-0.01em] text-fg transition-colors group-hover:text-brand-text">
        {page.title}
      </span>
    </Link>
  );
}
