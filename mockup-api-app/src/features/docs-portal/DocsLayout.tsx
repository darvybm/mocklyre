import { Popover } from "radix-ui";
import { useId, useState } from "react";
import { Link, NavLink, Outlet, useLocation } from "react-router";

import { Logo } from "@/components/brand/Logo";
import { IconChevronRight, IconClose, IconGithub, IconMenu } from "@/components/icons";
import { ThemeToggle } from "@/components/layout/ThemeToggle";
import { connectorOf } from "@/features/connectors/catalog";
import { ConnectorLogo } from "@/features/connectors/ConnectorLogo";
import { cn } from "@/lib/cn";
import { GITHUB_URL } from "@/lib/links";

import { DocsSearch } from "./DocsSearch";
import { iconOf } from "./page-icons";
import type { DocsSubpage } from "./pages";
import { SECTIONS } from "./pages";

const itemClass = (isActive: boolean) =>
  cn(
    "group -ml-px flex min-w-0 flex-1 items-center gap-2.5 border-l py-[5px] pl-3.5 text-[14px] transition-colors duration-150",
    isActive
      ? "border-brand font-medium text-fg"
      : "border-transparent text-fg-muted hover:border-line-strong hover:text-fg",
  );

/**
 * A page of the menu, with its icon. When it has subpages (the connectors), a chevron opens them
 * below it in their groups; they start open while one of them, or the page, is being read.
 */
function NavItem({
  section,
  page,
  onNavigate,
}: {
  section: string;
  page: (typeof SECTIONS)[number]["pages"][number];
  onNavigate?: () => void;
}) {
  const { pathname } = useLocation();
  const path = `/docs/${section}/${page.slug}`;
  const children = "children" in page ? page.children : [];
  const [toggled, setToggled] = useState<boolean>();
  const open = toggled ?? pathname.startsWith(`${path}/`);
  const Icon = iconOf(section, page.slug);
  const listId = useId();

  return (
    <li>
      <div className="flex items-center">
        <NavLink
          to={path}
          end
          onClick={onNavigate}
          className={({ isActive }) => itemClass(isActive)}
        >
          {({ isActive }) => (
            <>
              <Icon
                aria-hidden
                className={cn(
                  "size-4 shrink-0 transition-colors duration-150",
                  isActive ? "text-brand" : "text-fg-subtle group-hover:text-fg-muted",
                )}
              />
              <span className="truncate">{page.title}</span>
            </>
          )}
        </NavLink>
        {children.length > 0 && (
          <button
            type="button"
            onClick={() => setToggled(!open)}
            aria-expanded={open}
            aria-controls={listId}
            aria-label={open ? `Cerrar ${page.title}` : `Abrir ${page.title}`}
            className="grid size-7 shrink-0 place-items-center rounded-md text-fg-subtle transition-colors hover:bg-subtle hover:text-fg"
          >
            <IconChevronRight
              aria-hidden
              className={cn("size-3.5 transition-transform duration-200", open && "rotate-90")}
            />
          </button>
        )}
      </div>
      {children.length > 0 && open && (
        <div
          id={listId}
          className="mt-1 mb-2 ml-[22px] flex flex-col gap-3 border-l border-dashed border-line-strong/70 pl-1"
        >
          {groupsOf(children).map(([group, items]) => (
            <div key={group}>
              <p className="py-1 pl-3.5 text-[12.5px] font-medium text-fg-subtle">{group}</p>
              <ul className="flex flex-col">
                {items.map((child) => {
                  const connector = child.connector ? connectorOf(child.connector) : undefined;
                  return (
                    <li key={child.slug}>
                      <NavLink
                        to={`${path}/${child.slug}`}
                        onClick={onNavigate}
                        className={({ isActive }) =>
                          cn(
                            "group flex items-center gap-2.5 rounded-md py-[4px] pl-3.5 text-[13.5px] transition-colors duration-150",
                            isActive
                              ? "font-medium text-brand-text"
                              : "text-fg-muted hover:text-fg",
                          )
                        }
                      >
                        {connector && (
                          <ConnectorLogo connector={connector} color="hover" className="size-3.5" />
                        )}
                        <span className="truncate">{child.title}</span>
                      </NavLink>
                    </li>
                  );
                })}
              </ul>
            </div>
          ))}
        </div>
      )}
    </li>
  );
}

/** Subpages in their groups, in the order they come. */
function groupsOf(children: readonly DocsSubpage[]) {
  const groups = new Map<string, DocsSubpage[]>();
  for (const child of children) {
    const list = groups.get(child.group) ?? [];
    list.push(child);
    groups.set(child.group, list);
  }
  return [...groups];
}

/**
 * The sections and their pages, as the sidebar and the mobile menu list them. Each section's pages
 * hang from a thin rail, and the page being read marks it in orange, like the console's tabs.
 */
function SectionsNav({ onNavigate }: { onNavigate?: () => void }) {
  return (
    <nav aria-label="Documentación" className="flex flex-col gap-8">
      {SECTIONS.map((section) => (
        <div key={section.slug} className="flex flex-col gap-2.5">
          <p className="text-[13px] font-semibold tracking-[-0.005em] text-fg">{section.title}</p>
          <ul className="flex flex-col border-l border-line">
            {section.pages.map((page) => (
              <NavItem key={page.slug} section={section.slug} page={page} onNavigate={onNavigate} />
            ))}
          </ul>
        </div>
      ))}
    </nav>
  );
}

/**
 * The documentation portal's frame: a header with the search, the sections on the left and the
 * page in the middle (the page adds its own table of contents on the right). Public: it needs no
 * account, so anyone can read how to install and use Mocklyre.
 */
export function DocsLayout() {
  const [menuOpen, setMenuOpen] = useState(false);

  return (
    <div className="min-h-dvh overflow-x-clip bg-canvas">
      <Popover.Root open={menuOpen} onOpenChange={setMenuOpen}>
        <Popover.Anchor asChild>
          <header className="sticky top-0 z-40 border-b border-line bg-canvas/85 backdrop-blur-xl">
            <div className="mx-auto flex h-16 max-w-[1440px] items-center gap-4 px-4 sm:px-6">
              <Link to="/" aria-label="Mocklyre" className="flex shrink-0">
                <Logo className="h-[22px]" />
              </Link>
              <Link
                to="/docs"
                className="hidden border-l border-line pl-4 text-[15px] font-medium text-fg sm:block"
              >
                Documentación
              </Link>

              <div className="ml-auto flex items-center gap-1.5">
                <DocsSearch />
                <a
                  href={GITHUB_URL}
                  target="_blank"
                  rel="noreferrer"
                  aria-label="GitHub (se abre en una pestaña nueva)"
                  className="grid size-9 place-items-center rounded-full text-fg-muted transition-colors hover:bg-subtle hover:text-fg"
                >
                  <IconGithub className="size-[18px]" />
                </a>
                <ThemeToggle />
                <Link
                  to="/app"
                  className="ml-1 hidden h-9 items-center rounded-full bg-brand px-4 text-sm font-semibold text-brand-fg transition-opacity hover:opacity-90 sm:inline-flex"
                >
                  Entrar a la consola
                </Link>
                <Popover.Trigger asChild>
                  <button
                    type="button"
                    aria-label={menuOpen ? "Cerrar menú" : "Abrir menú"}
                    className="grid size-9 place-items-center rounded-full text-fg-muted transition-colors hover:bg-subtle hover:text-fg lg:hidden"
                  >
                    {menuOpen ? <IconClose className="size-5" /> : <IconMenu className="size-5" />}
                  </button>
                </Popover.Trigger>
              </div>
            </div>
          </header>
        </Popover.Anchor>
        <Popover.Portal>
          <Popover.Content
            align="end"
            sideOffset={8}
            className="z-50 max-h-[75dvh] w-[calc(100vw-1.5rem)] max-w-sm overflow-y-auto rounded-2xl border border-line bg-surface p-4 shadow-overlay data-[state=open]:animate-pop-in lg:hidden"
          >
            <SectionsNav onNavigate={() => setMenuOpen(false)} />
          </Popover.Content>
        </Popover.Portal>
      </Popover.Root>

      <div className="mx-auto flex max-w-[1440px] gap-10 px-4 sm:px-6">
        <aside className="sticky top-16 scrollbar-none hidden h-[calc(100dvh-4rem)] w-64 shrink-0 overflow-y-auto mask-[linear-gradient(to_bottom,transparent,#000_24px,#000_calc(100%-48px),transparent)] py-10 pr-4 lg:block">
          <SectionsNav />
        </aside>
        <div className="min-w-0 flex-1">
          <Outlet />
        </div>
      </div>
    </div>
  );
}
