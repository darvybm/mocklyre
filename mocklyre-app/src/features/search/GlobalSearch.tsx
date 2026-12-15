import { Dialog } from "radix-ui";
import { useEffect, useMemo, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { Link, useNavigate } from "react-router";

import {
  IconSearch,
  NavEndpoints,
  NavProjects,
  NavResources,
  NavScenarios,
  NavStreams,
  NavWebhooks,
} from "@/components/icons";
import { GLOBAL_NAV, PROJECT_NAV } from "@/components/layout/navigation";
import { Kbd } from "@/components/ui/Kbd";
import { useCurrentUser } from "@/features/auth/api";
import { useEndpoints } from "@/features/endpoints/api";
import { useProjects } from "@/features/projects/api";
import { useResources } from "@/features/resources/api";
import { useScenarios } from "@/features/scenarios/api";
import { useStreams } from "@/features/streams/api";
import { useWebhooks } from "@/features/webhooks/api";
import { cn } from "@/lib/cn";

import { searchItems, type SearchItem } from "./search-items";

/**
 * The console's search: the box in the top bar (and Ctrl K or ⌘ K) opens a dialog that goes to
 * any section, project or, inside a project, any of its resources, endpoints, streams, webhooks
 * and scenarios.
 */
export function GlobalSearch({ projectId }: { projectId: string | undefined }) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "k") {
        event.preventDefault();
        setOpen(true);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  const close = () => setOpen(false);
  return (
    <Dialog.Root open={open} onOpenChange={setOpen}>
      <Dialog.Trigger className="hidden h-10 w-80 items-center gap-2.5 rounded-xl border border-line bg-surface pr-2 pl-3.5 text-sm text-fg-subtle transition-colors hover:border-line-strong hover:text-fg-muted md:flex">
        <IconSearch className="size-[18px]" aria-hidden />
        <span className="flex-1 text-left">{t("common.search")}</span>
        <Kbd>Ctrl K</Kbd>
      </Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-50 bg-overlay backdrop-blur-[2px] data-[state=open]:animate-fade-in" />
        <Dialog.Content
          aria-describedby={undefined}
          className="fixed top-[12dvh] left-1/2 z-50 w-[calc(100vw-2rem)] max-w-xl -translate-x-1/2 overflow-hidden rounded-2xl border border-line bg-surface shadow-overlay data-[state=open]:animate-pop-in"
        >
          <Dialog.Title className="sr-only">{t("common.search")}</Dialog.Title>
          {/* What a project holds is only asked for once the search opens. */}
          {projectId ? (
            <ProjectSearch projectId={projectId} onGo={close} />
          ) : (
            <SearchPanel items={[]} sections={[]} onGo={close} />
          )}
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

function ProjectSearch({ projectId, onGo }: { projectId: string; onGo: () => void }) {
  const { t } = useTranslation();
  const resources = useResources(projectId);
  const endpoints = useEndpoints(projectId);
  const streams = useStreams(projectId);
  const webhooks = useWebhooks(projectId);
  const scenarios = useScenarios(projectId);

  const base = `/app/projects/${projectId}`;
  const sections = PROJECT_NAV.map((item): SearchItem => ({
    id: item.labelKey,
    kind: t("search.kinds.section"),
    title: t(item.labelKey),
    icon: item.icon,
    to: item.to ? `${base}/${item.to}` : base,
  }));
  const items: SearchItem[] = [
    ...(resources.data ?? []).map((resource) => ({
      id: resource.id,
      kind: t("search.kinds.resource"),
      title: resource.name,
      detail: resource.basePath,
      icon: NavResources,
      to: `${base}/resources/${resource.id}`,
    })),
    ...(endpoints.data?.content ?? []).map((endpoint) => ({
      id: endpoint.id,
      kind: t("search.kinds.endpoint"),
      title: endpoint.name || endpoint.pathTemplate,
      detail: `${endpoint.method} ${endpoint.pathTemplate}`,
      icon: NavEndpoints,
      to: `${base}/endpoints/${endpoint.id}`,
    })),
    ...(streams.data ?? []).map((stream) => ({
      id: stream.id,
      kind: t("search.kinds.stream"),
      title: stream.name,
      detail: stream.path,
      icon: NavStreams,
      to: `${base}/streams/${stream.id}`,
    })),
    ...(webhooks.data ?? []).map((webhook) => ({
      id: webhook.id,
      kind: t("search.kinds.webhook"),
      title: webhook.name,
      detail: webhook.url,
      icon: NavWebhooks,
      to: `${base}/webhooks/${webhook.id}`,
    })),
    ...(scenarios.data ?? []).map((scenario) => ({
      id: scenario.id,
      kind: t("search.kinds.scenario"),
      title: scenario.name,
      detail: scenario.slug,
      icon: NavScenarios,
      to: `${base}/scenarios/${scenario.id}`,
    })),
  ];
  const loading = [resources, endpoints, streams, webhooks, scenarios].some(
    (query) => query.isPending,
  );

  return <SearchPanel items={items} sections={sections} loading={loading} onGo={onGo} />;
}

interface SearchPanelProps {
  items: SearchItem[];
  /** The project's sections, listed before anything is typed. */
  sections: SearchItem[];
  loading?: boolean;
  onGo: () => void;
}

function SearchPanel({ items, sections, loading = false, onGo }: SearchPanelProps) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const user = useCurrentUser();
  const projects = useProjects();
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState(0);
  const list = useRef<HTMLUListElement>(null);

  const places = useMemo(
    () => [
      ...sections,
      ...GLOBAL_NAV.filter((item) => !item.adminOnly || user.role === "ADMIN").map(
        (item): SearchItem => ({
          id: item.labelKey,
          kind: t("search.kinds.section"),
          title: t(item.labelKey),
          icon: item.icon,
          to: `/app/${item.to}`,
        }),
      ),
    ],
    [sections, user.role, t],
  );
  const own = useMemo(
    () =>
      (projects.data?.content ?? []).map((project): SearchItem => ({
        id: project.id,
        kind: t("search.kinds.project"),
        title: project.name,
        detail: `/m/${project.publicId}`,
        icon: NavProjects,
        to: `/app/projects/${project.id}`,
      })),
    [projects.data, t],
  );

  const typed = query.trim();
  const results = typed ? searchItems([...places, ...items, ...own], typed) : [...places, ...own];
  const current = Math.min(selected, results.length - 1);

  const select = (index: number) => {
    setSelected(index);
    list.current?.children[index]?.scrollIntoView({ block: "nearest" });
  };

  return (
    <>
      <div className="flex items-center gap-3 border-b border-line px-4">
        <IconSearch className="size-[18px] text-fg-subtle" aria-hidden />
        <input
          aria-label={t("common.search")}
          placeholder={t(sections.length > 0 ? "search.inProject" : "search.everywhere")}
          value={query}
          onChange={(event) => {
            setQuery(event.target.value);
            setSelected(0);
          }}
          onKeyDown={(event) => {
            if (event.key === "ArrowDown") {
              event.preventDefault();
              select(Math.min(current + 1, results.length - 1));
            } else if (event.key === "ArrowUp") {
              event.preventDefault();
              select(Math.max(current - 1, 0));
            } else if (event.key === "Enter" && results[current]) {
              event.preventDefault();
              onGo();
              void navigate(results[current].to);
            }
          }}
          className="h-14 flex-1 bg-transparent text-[15px] text-fg outline-none placeholder:text-fg-subtle"
        />
      </div>
      {typed && results.length === 0 && (
        <output className="block px-5 py-10 text-center text-sm text-fg-muted">
          {loading || projects.isPending
            ? t("common.loading")
            : t("search.empty", { query: typed })}
        </output>
      )}
      <ul ref={list} className="max-h-[50dvh] overflow-y-auto p-2 empty:hidden">
        {results.map((item, index) => (
          <li key={`${item.kind}-${item.id}`}>
            <Link
              to={item.to}
              onClick={onGo}
              onMouseMove={() => setSelected(index)}
              aria-current={index === current ? "true" : undefined}
              className={cn(
                "flex items-center gap-3 rounded-lg px-3 py-2",
                index === current && "bg-subtle",
              )}
            >
              <item.icon className="size-[18px] shrink-0 text-fg-muted" aria-hidden />
              <span className="min-w-0 flex-1">
                <span className="block truncate text-sm font-medium text-fg">{item.title}</span>
                {item.detail && (
                  <span className="block truncate font-mono text-xs text-fg-muted">
                    {item.detail}
                  </span>
                )}
              </span>
              <span className="shrink-0 text-xs text-fg-muted">{item.kind}</span>
            </Link>
          </li>
        ))}
      </ul>
    </>
  );
}
