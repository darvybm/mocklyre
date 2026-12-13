import { useDeferredValue, useState } from "react";
import { useTranslation } from "react-i18next";
import { useParams, useSearchParams } from "react-router";

import {
  IconChevronDown,
  IconCode,
  IconCollection,
  IconCollectionRemove,
  IconEdit,
  IconFile,
  IconMore,
  IconPlus,
  IconSort,
  IconStartImport,
  IconTerminal,
  IconUpload,
  IllustrationRoute,
  IllustrationSearch,
} from "@/components/icons";
import { LoadError } from "@/components/ui/LoadError";
import { CopyButton } from "@/components/ui/CopyButton";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuTrigger,
} from "@/components/ui/DropdownMenu";
import { Dialog } from "@/components/ui/Dialog";
import { EmptyState } from "@/components/ui/EmptyState";
import { HelpHint } from "@/components/ui/HelpHint";
import { FilterBar } from "@/components/ui/FilterBar";
import { FilterPills } from "@/components/ui/FilterPills";
import { SearchInput } from "@/components/ui/SearchInput";
import { Select } from "@/components/ui/Select";
import { Skeleton } from "@/components/ui/Skeleton";
import { toast } from "@/components/ui/toast";
import { ImportDialog, type ImportHint } from "@/features/portability/ImportDialog";
import { mockBaseUrl, useProject } from "@/features/projects/api";
import { ScenarioNotice } from "@/features/scenarios/ScenarioNotice";
import { cn } from "@/lib/cn";

import {
  HTTP_METHODS,
  useEndpoints,
  useRemoveCollection,
  type EndpointSummary,
  type HttpMethod,
} from "./api";
import { RenameCollectionDialog } from "./CollectionDialogs";
import { collectionsOf, groupEndpoints, type EndpointGroup } from "./collections";
import { MethodFilter } from "./MethodFilter";
import { EndpointRow } from "./EndpointRow";
import { useProjectUsage } from "./usage";
import { NewEndpointDialog } from "./NewEndpointDialog";

const STATUSES = ["all", "enabled", "disabled", "expired"] as const;
const SORTS = ["path", "recent", "name"] as const;
type Status = (typeof STATUSES)[number];
type Sort = (typeof SORTS)[number];

/** Other formats the import reads, each with its icon; the dialog tells them apart by content. */
const IMPORTS = [
  { source: "openapi", Icon: IconCode },
  { source: "postman", Icon: IconFile },
  { source: "curl", Icon: IconTerminal },
] as const;

const pick = <T extends string>(options: readonly T[], value: string | null, fallback: T): T =>
  options.find((option) => option === value) ?? fallback;

const normalize = (text: string) =>
  text
    .normalize("NFD")
    .replaceAll(/\p{Diacritic}/gu, "")
    .toLowerCase();

/** What remembers whether a group is folded: its kind and name. */
const keyOf = (group: EndpointGroup) =>
  group.kind === "all" ? "all" : `${group.kind}:${group.name}`;

/** Values of the collection filter that are not collection names. */
const ALL_COLLECTIONS = "__all__";
const NO_COLLECTION = "__none__";

const COMPARE: Record<Sort, (a: EndpointSummary, b: EndpointSummary) => number> = {
  path: (a, b) => a.pathTemplate.localeCompare(b.pathTemplate) || a.method.localeCompare(b.method),
  recent: (a, b) => b.updatedAt.localeCompare(a.updatedAt),
  name: (a, b) => a.name.localeCompare(b.name, "es"),
};

/**
 * A project's endpoints: create or import, search, filter by collection, status and method, and
 * quick actions on each one. Endpoints are grouped by collection, the rest by resource (their
 * first path segment).
 */
export function EndpointsPage() {
  const { t } = useTranslation();
  const { projectId = "" } = useParams();
  const project = useProject(projectId);
  const usage = useProjectUsage(projectId);
  const endpoints = useEndpoints(projectId);
  const [params, setParams] = useSearchParams();
  const [importing, setImporting] = useState(false);
  // What the user said they bring: only the example in the editor changes.
  const [hint, setHint] = useState<ImportHint>("mocklyre");
  const importFrom = (from: ImportHint) => {
    setHint(from);
    setImporting(true);
  };
  const [query, setQuery] = useState("");
  const search = useDeferredValue(query);
  // Read once: whether an endpoint has expired does not need to tick while the page is open.
  const [now] = useState(() => Date.now());

  const status = pick(STATUSES, params.get("status"), "all");
  const collectionFilter = params.get("collection") ?? ALL_COLLECTIONS;
  // Folded groups, by their key; a group starts unfolded.
  const [folded, setFolded] = useState<ReadonlySet<string>>(() => new Set());
  const [renaming, setRenaming] = useState<string | null>(null);
  const removeCollection = useRemoveCollection(projectId);
  const sort = pick(SORTS, params.get("sort"), "path");
  const methods = (params.get("method") ?? "")
    .split(",")
    .filter((value): value is HttpMethod => HTTP_METHODS.some((method) => method === value));

  const setParam = (key: string, value: string, fallback: string) =>
    setParams(
      (current) => {
        const next = new URLSearchParams(current);
        if (value === fallback) {
          next.delete(key);
        } else {
          next.set(key, value);
        }
        return next;
      },
      { replace: true },
    );
  // The "new endpoint" dialog lives in the URL (?new=1), like the projects one.
  const creating = params.get("new") === "1";
  const toggleMethod = (method: HttpMethod) => {
    const next = methods.includes(method)
      ? methods.filter((value) => value !== method)
      : [...methods, method];
    setParam("method", next.join(","), "");
  };

  const isExpired = (endpoint: EndpointSummary) =>
    endpoint.expiresAt !== null && new Date(endpoint.expiresAt).getTime() <= now;
  const matchesStatus = (endpoint: EndpointSummary, option: Status) =>
    option === "all" ||
    (option === "expired"
      ? isExpired(endpoint)
      : option === "enabled"
        ? endpoint.enabled && !isExpired(endpoint)
        : !endpoint.enabled);

  const all = endpoints.data?.content ?? [];
  const collections = collectionsOf(all);
  const collectionNames = collections.map((collection) => collection.name);
  const matchesCollection = (endpoint: EndpointSummary) =>
    collectionFilter === ALL_COLLECTIONS ||
    (collectionFilter === NO_COLLECTION
      ? !endpoint.collection
      : endpoint.collection === collectionFilter);
  const term = normalize(search.trim());
  const visible = all
    .filter(matchesCollection)
    .filter((endpoint) => matchesStatus(endpoint, status))
    .filter((endpoint) => methods.length === 0 || methods.includes(endpoint.method))
    .filter((endpoint) => normalize(`${endpoint.pathTemplate} ${endpoint.name}`).includes(term))
    .toSorted(COMPARE[sort]);
  // What each method would show, with the status and the search applied.
  const methodCounts: Record<HttpMethod, number> = { GET: 0, POST: 0, PUT: 0, PATCH: 0, DELETE: 0 };
  for (const endpoint of all) {
    if (
      matchesCollection(endpoint) &&
      matchesStatus(endpoint, status) &&
      normalize(`${endpoint.pathTemplate} ${endpoint.name}`).includes(term)
    ) {
      methodCounts[endpoint.method] += 1;
    }
  }

  // By collection, then the rest by resource, when sorted by path; other orders read as one list.
  const groups = groupEndpoints(visible, sort === "path");
  const toggleFolded = (key: string) =>
    setFolded((current) => {
      const next = new Set(current);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });

  const publicId = project.data?.publicId ?? "";
  const newButton = (
    <button
      type="button"
      onClick={() => setParam("new", "1", "")}
      className="group/new inline-flex h-11 shrink-0 items-center gap-2 rounded-xl bg-brand px-4 text-[15px] font-semibold text-brand-fg transition-colors hover:bg-brand-hover"
    >
      <IconPlus
        className="size-[18px] transition-transform duration-300 group-hover/new:rotate-90"
        aria-hidden
      />
      {t("endpoints.new")}
    </button>
  );
  const importMenu = (
    <DropdownMenu>
      <DropdownMenuTrigger className="inline-flex h-11 shrink-0 items-center gap-2 rounded-xl border border-line-strong px-4 text-[15px] font-medium text-fg transition-colors hover:bg-subtle data-[state=open]:bg-subtle">
        <IconStartImport className="size-[18px]" aria-hidden />
        {t("endpoints.import.label")}
        <IconChevronDown className="size-4 text-fg-subtle" aria-hidden />
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-64">
        <DropdownMenuLabel>{t("endpoints.import.from")}</DropdownMenuLabel>
        <DropdownMenuItem icon={<IconUpload />} onSelect={() => importFrom("mocklyre")}>
          {t("endpoints.import.mocklyre")}
        </DropdownMenuItem>
        {IMPORTS.map(({ source, Icon }) => (
          <DropdownMenuItem key={source} icon={<Icon />} onSelect={() => importFrom(source)}>
            {t(`endpoints.import.${source}`)}
          </DropdownMenuItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  );

  return (
    <div className="flex flex-col gap-6">
      <div className="relative">
        <div
          aria-hidden
          className="pointer-events-none absolute -inset-x-4 -top-6 -z-10 h-48 bg-[radial-gradient(var(--color-dot-strong)_1px,transparent_1px)] mask-[radial-gradient(ellipse_70%_100%_at_30%_0%,#000_10%,transparent_70%)] bg-size-[18px_18px] lg:-inset-x-6"
        />
        <div className="relative flex flex-col gap-5 sm:flex-row sm:items-end sm:justify-between">
          <div className="flex min-w-0 flex-col gap-2">
            <span className="flex items-center gap-2">
              <h1 className="text-[32px] leading-tight font-bold tracking-[-0.03em]">
                {t("endpoints.title")}
              </h1>
              <HelpHint label={t("endpoints.helpLabel")}>{t("endpoints.help")}</HelpHint>
            </span>
            {publicId && (
              <p className="flex items-center gap-1 font-mono text-sm text-fg-muted">
                <span className="truncate">
                  {mockBaseUrl(publicId).replace(/^https?:\/\//, "")}
                </span>
                <CopyButton value={mockBaseUrl(publicId)} label={t("nav.copyMockUrl")} />
              </p>
            )}
          </div>
          {all.length > 0 && (
            <div className="flex flex-wrap items-center gap-2">
              {importMenu}
              {newButton}
            </div>
          )}
        </div>
      </div>

      <ScenarioNotice projectId={projectId} module="endpoints" />

      {endpoints.isPending ? (
        <div className="flex flex-col gap-3">
          <Skeleton className="h-11 w-full rounded-xl" />
          <Skeleton className="h-72 w-full rounded-2xl" />
        </div>
      ) : endpoints.isError ? (
        <LoadError
          error={endpoints.error}
          what={t("endpoints.loadError")}
          onRetry={() => void endpoints.refetch()}
          retrying={endpoints.isFetching}
        />
      ) : all.length === 0 ? (
        <div className="rounded-2xl border border-dashed border-line-strong">
          <EmptyState
            icon={IllustrationRoute}
            title={t("endpoints.empty.title")}
            description={t("endpoints.empty.description")}
            action={
              <div className="flex flex-wrap justify-center gap-2">
                {newButton}
                {importMenu}
              </div>
            }
          />
        </div>
      ) : (
        <>
          {/* Toolbar: status tabs on the left; search, method and order on the right. */}
          <FilterBar
            filters={
              <FilterPills
                legend={t("endpoints.filters.status")}
                name="endpoint-status"
                value={status}
                onChange={(option) => setParam("status", option, "all")}
                options={STATUSES.map((option) => ({
                  value: option,
                  label: t(`endpoints.status.${option}`),
                  dot:
                    option === "all"
                      ? undefined
                      : option === "enabled"
                        ? "bg-success"
                        : option === "expired"
                          ? "bg-danger"
                          : "bg-fg-subtle",
                  count: all.filter((endpoint) => matchesStatus(endpoint, option)).length,
                }))}
              />
            }
          >
            <SearchInput
              value={query}
              onChange={setQuery}
              label={t("endpoints.search")}
              className="min-w-0 flex-1 md:w-64 md:flex-none"
            />
            {collections.length > 0 && (
              <Select
                aria-label={t("endpoints.collections.filter")}
                value={
                  collectionFilter === ALL_COLLECTIONS ||
                  collectionFilter === NO_COLLECTION ||
                  collectionNames.includes(collectionFilter)
                    ? collectionFilter
                    : ALL_COLLECTIONS
                }
                onValueChange={(value) => setParam("collection", value, ALL_COLLECTIONS)}
                options={[
                  { value: ALL_COLLECTIONS, label: t("endpoints.collections.all") },
                  ...collections.map((collection) => ({
                    value: collection.name,
                    label: collection.name,
                  })),
                  { value: NO_COLLECTION, label: t("endpoints.collections.none") },
                ]}
                variant="ghost"
                leadingIcon={<IconCollection className="size-[18px]" aria-hidden />}
              />
            )}
            <MethodFilter
              legend={t("endpoints.filters.methods")}
              selected={methods}
              counts={methodCounts}
              onToggle={toggleMethod}
              onClear={() => setParam("method", "", "")}
            />
            <Select
              aria-label={t("endpoints.sort.label")}
              value={sort}
              onValueChange={(value) => setParam("sort", value, "path")}
              options={SORTS.map((option) => ({
                value: option,
                label: t(`endpoints.sort.${option}`),
              }))}
              variant="ghost"
              leadingIcon={<IconSort className="size-[18px]" aria-hidden />}
            />
          </FilterBar>

          {visible.length === 0 ? (
            <EmptyState
              icon={IllustrationSearch}
              title={t("endpoints.noResults.title")}
              description={t("endpoints.noResults.description")}
            />
          ) : (
            <div className="flex flex-col gap-7">
              {groups.map((group) => {
                const key = keyOf(group);
                const isFolded = folded.has(key);
                const listId = `endpoint-group-${key}`;
                return (
                  <section key={key} className="flex flex-col gap-3">
                    {group.kind !== "all" && (
                      <div className="flex items-center gap-1">
                        <h2 className="min-w-0">
                          <button
                            type="button"
                            onClick={() => toggleFolded(key)}
                            aria-expanded={!isFolded}
                            aria-controls={listId}
                            className="flex min-w-0 items-center gap-2.5 rounded-lg px-1 py-0.5 text-left transition-colors hover:text-brand-text"
                          >
                            <IconChevronDown
                              className={cn(
                                "size-4 shrink-0 text-fg-subtle transition-transform duration-200",
                                isFolded && "-rotate-90",
                              )}
                              aria-hidden
                            />
                            {group.kind === "collection" ? (
                              <>
                                <IconCollection
                                  className="size-[18px] shrink-0 text-fg-muted"
                                  aria-hidden
                                />
                                <span className="truncate text-lg font-semibold tracking-tight text-fg">
                                  {group.name}
                                </span>
                              </>
                            ) : (
                              <span className="truncate font-mono text-lg font-semibold tracking-tight text-fg">
                                {group.name}
                              </span>
                            )}
                            <span className="shrink-0 text-sm text-fg-subtle">
                              {t("endpoints.groupCount", { count: group.items.length })}
                            </span>
                          </button>
                        </h2>
                        {group.kind === "collection" && (
                          <DropdownMenu>
                            <DropdownMenuTrigger
                              aria-label={t("endpoints.collections.actions", { name: group.name })}
                              className="grid size-8 shrink-0 place-items-center rounded-lg text-fg-subtle transition-colors hover:bg-subtle hover:text-fg data-[state=open]:bg-subtle data-[state=open]:text-fg"
                            >
                              <IconMore className="size-5" aria-hidden />
                            </DropdownMenuTrigger>
                            <DropdownMenuContent align="start">
                              <DropdownMenuItem
                                icon={<IconEdit />}
                                onSelect={() => setRenaming(group.name)}
                              >
                                {t("endpoints.collections.rename")}
                              </DropdownMenuItem>
                              <DropdownMenuItem
                                icon={<IconCollectionRemove />}
                                onSelect={() =>
                                  removeCollection.mutate(group.name, {
                                    onSuccess: () =>
                                      toast.success(
                                        t("endpoints.collections.removed", { name: group.name }),
                                        t("endpoints.collections.removedDescription"),
                                      ),
                                    onError: () => toast.error(t("endpoints.collections.failed")),
                                  })
                                }
                              >
                                {t("endpoints.collections.remove")}
                              </DropdownMenuItem>
                            </DropdownMenuContent>
                          </DropdownMenu>
                        )}
                      </div>
                    )}
                    {!isFolded && (
                      <ul id={listId} className="flex flex-col gap-2">
                        {group.items.map((endpoint) => (
                          <li key={endpoint.id}>
                            <EndpointRow
                              endpoint={endpoint}
                              projectId={projectId}
                              publicId={publicId}
                              auth={project.data?.auth}
                              usage={usage.data?.byEndpoint.get(endpoint.id)}
                              usageDays={usage.data?.days ?? []}
                              expired={isExpired(endpoint)}
                              collections={collectionNames}
                            />
                          </li>
                        ))}
                      </ul>
                    )}
                  </section>
                );
              })}
            </div>
          )}
        </>
      )}
      <Dialog open={creating} onOpenChange={(open) => setParam("new", open ? "1" : "", "")}>
        {creating && publicId && (
          <NewEndpointDialog
            projectId={projectId}
            publicId={publicId}
            projectAuthType={project.data?.auth.type ?? "NONE"}
          />
        )}
      </Dialog>
      <ImportDialog
        projectId={projectId}
        open={importing}
        onOpenChange={setImporting}
        hint={hint}
      />
      <Dialog open={renaming !== null} onOpenChange={(open) => !open && setRenaming(null)}>
        {renaming !== null && (
          <RenameCollectionDialog
            projectId={projectId}
            name={renaming}
            collections={collectionNames}
            onDone={() => setRenaming(null)}
          />
        )}
      </Dialog>
    </div>
  );
}
