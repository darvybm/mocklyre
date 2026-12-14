import { useTranslation } from "react-i18next";
import { Link, useParams } from "react-router";

import { Bird } from "@/components/brand/Bird";
import { Logo } from "@/components/brand/Logo";
import {
  IconArrowRight,
  IllustrationSearch,
  NavEndpoints,
  NavResources,
  NavStreams,
  NavWebhooks,
} from "@/components/icons";
import { ThemeToggle } from "@/components/layout/ThemeToggle";
import { EmptyState } from "@/components/ui/EmptyState";
import { Skeleton } from "@/components/ui/Skeleton";
import { mockBaseUrl } from "@/features/projects/api";

import { usePublicDocs } from "./api";
import type { Docs } from "./docs-model";
import { DocsDownloads } from "./DocsActions";
import { DocsView } from "./DocsView";

/** What the project holds, as small counts under its name; the empty kinds are left out. */
function Counts({ docs }: { docs: Docs }) {
  const { t } = useTranslation();
  const counts = [
    {
      key: "resources",
      icon: NavResources,
      // Resources that only hold data have no routes, so the docs leave them out.
      count: docs.resources.filter((resource) => resource.operations.length > 0).length,
    },
    { key: "endpoints", icon: NavEndpoints, count: docs.endpoints.length },
    { key: "streams", icon: NavStreams, count: docs.streams.length },
    { key: "webhooks", icon: NavWebhooks, count: docs.webhooks.length },
  ] as const;
  return (
    <ul className="flex flex-wrap gap-2">
      {counts
        .filter(({ count }) => count > 0)
        .map(({ key, icon: Icon, count }) => (
          <li
            key={key}
            className="inline-flex items-center gap-2 rounded-full bg-surface px-3 py-1.5 text-sm text-fg-muted shadow-card"
          >
            <Icon className="size-4 text-brand" aria-hidden />
            {t(`docs.public.counts.${key}`, { count })}
          </li>
        ))}
    </ul>
  );
}

/**
 * Closing the page, where a reader who liked these docs can learn what made them: a dark card
 * with the brand's bird, what Mocklyre does and the ways in.
 */
function MadeWithMocklyre() {
  const { t } = useTranslation();
  return (
    <aside
      aria-labelledby="made-with-title"
      data-theme="dark"
      className="relative overflow-hidden rounded-[28px] bg-[#16191E] px-6 py-10 text-fg sm:px-10 sm:py-12"
    >
      <svg
        aria-hidden
        viewBox="0 0 440 430"
        className="pointer-events-none absolute -right-10 -bottom-24 h-[150%] w-auto text-white opacity-[0.06]"
      >
        <Bird x={20} y={20} width={400} rotate={-10} eye="currentColor" />
      </svg>
      <div className="relative flex max-w-xl flex-col gap-4">
        <Logo className="h-6 w-auto self-start" />
        <h2
          id="made-with-title"
          className="text-[clamp(26px,3vw,34px)] leading-tight font-semibold tracking-[-0.03em]"
        >
          {t("docs.public.promo.title")}
        </h2>
        <p className="text-[15px] leading-relaxed text-fg-muted">
          {t("docs.public.promo.description")}
        </p>
        <div className="mt-2 flex flex-wrap gap-2.5">
          <Link
            to="/"
            className="group inline-flex h-11 items-center gap-2 rounded-xl bg-brand px-4 text-[15px] font-semibold text-brand-fg transition-colors hover:bg-brand-hover"
          >
            {t("docs.public.promo.cta")}
            <IconArrowRight
              className="size-4 transition-transform duration-150 group-hover:translate-x-[3px]"
              aria-hidden
            />
          </Link>
          <Link
            to="/docs"
            className="inline-flex h-11 items-center rounded-xl border border-line-strong px-4 text-[15px] font-medium text-fg transition-colors hover:bg-subtle"
          >
            {t("docs.public.promo.docs")}
          </Link>
        </div>
      </div>
    </aside>
  );
}

/**
 * Shared docs, read-only and without signing in, at /docs/{publicId}: the project's API as a
 * reference page, framed like Mocklyre's own documentation, and a word on what made it.
 */
export function PublicDocsPage() {
  const { t } = useTranslation();
  const { publicId = "" } = useParams();
  const docs = usePublicDocs(publicId);
  const data = docs.data;

  return (
    <div className="min-h-dvh overflow-x-clip bg-canvas text-fg">
      <header className="sticky top-0 z-30 border-b border-line bg-canvas/85 backdrop-blur-xl">
        <div className="mx-auto flex h-16 max-w-[90rem] items-center gap-4 px-4 lg:px-8">
          <Link to="/" aria-label="Mocklyre" className="flex shrink-0">
            <Logo className="h-[22px]" />
          </Link>
          {data && (
            <span className="min-w-0 truncate border-l border-line pl-4 text-[15px] font-medium">
              {data.project.name}
            </span>
          )}
          <div className="ml-auto flex items-center gap-1.5">
            <ThemeToggle />
            <Link
              to="/"
              className="ml-1 hidden h-9 items-center rounded-full bg-brand px-4 text-sm font-semibold text-brand-fg transition-opacity hover:opacity-90 sm:inline-flex"
            >
              {t("docs.public.cta")}
            </Link>
          </div>
        </div>
      </header>

      <main className="mx-auto flex max-w-[90rem] flex-col gap-12 px-4 pb-16 lg:px-8">
        {docs.isPending ? (
          <div className="flex flex-col gap-4 pt-10">
            <Skeleton className="h-12 w-72 rounded-xl" />
            <Skeleton className="h-72 rounded-xl" />
          </div>
        ) : !data ? (
          <div className="pt-16">
            <EmptyState
              icon={IllustrationSearch}
              title={t("docs.public.notFoundTitle")}
              description={t("docs.public.notFoundDescription")}
            />
          </div>
        ) : (
          <>
            {/* The project's cover, on the dot grid the console and the landing use. */}
            <div className="relative pt-12 pb-2">
              <div
                aria-hidden
                className="pointer-events-none absolute -inset-x-4 top-0 -z-10 h-64 bg-[radial-gradient(var(--color-dot-strong)_1px,transparent_1px)] mask-[radial-gradient(ellipse_70%_100%_at_25%_0%,#000_10%,transparent_70%)] bg-size-[18px_18px] lg:-inset-x-8"
              />
              <div className="flex flex-col gap-6 sm:flex-row sm:items-end sm:justify-between">
                <div className="flex min-w-0 flex-col gap-4">
                  <h1 className="text-[clamp(34px,4vw,48px)] leading-[1.05] font-bold tracking-[-0.04em]">
                    {data.project.name}
                  </h1>
                  <Counts docs={data} />
                </div>
                <DocsDownloads docs={data} baseUrl={mockBaseUrl(data.project.publicId)} />
              </div>
            </div>

            <DocsView docs={data} baseUrl={mockBaseUrl(data.project.publicId)} />

            <MadeWithMocklyre />
          </>
        )}
      </main>

      <footer className="border-t border-line py-6 text-center text-xs text-fg-subtle">
        <Link to="/" className="hover:text-fg">
          {t("docs.public.madeWith")}
        </Link>
      </footer>
    </div>
  );
}
