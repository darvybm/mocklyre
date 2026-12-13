import { useState, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link, useNavigate } from "react-router";

import { IconChevronDown, IconCopy, IconPlay, NavEndpoints, TabData } from "@/components/icons";
import { MethodBadge } from "@/components/ui/Badge";
import { CopyButton } from "@/components/ui/CopyButton";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/DropdownMenu";
import { Switch } from "@/components/ui/Switch";
import { toast } from "@/components/ui/toast";
import { EMPTY_REQUEST, type ConsoleRequest } from "@/features/console/console-request";
import { mockBaseUrl } from "@/features/projects/api";
import { cn } from "@/lib/cn";

import { HTTP_METHODS, useEndpoints } from "@/features/endpoints/api";

import { useRecords, type ResourceDetail } from "./api";
import { ALL_OPERATIONS } from "./resource-fields";
import type { ListFormat } from "./list-format";
import {
  METHOD_OF,
  ROUTE_GROUPS,
  STATUSES,
  styleOf,
  bodyOf,
  curlOf,
  hasBody,
  isOnRecord,
  listParamsOf,
  pagingHeaderOf,
  pathFor,
  responseOf,
  routeOf,
  sampleOf,
  type ListShape,
  type ResourceOperation,
} from "./resource-routes";

const json = (value: unknown) => JSON.stringify(value, null, 2);

const copy = async (text: string, message: string) => {
  await navigator.clipboard.writeText(text);
  toast.success(message);
};

/** A small mono heading over each block of a route's detail. */
function Block({
  title,
  aside,
  children,
}: {
  title: string;
  aside?: ReactNode;
  children: ReactNode;
}) {
  return (
    <section className="flex min-w-0 flex-col gap-2">
      <div className="flex items-center justify-between gap-2">
        <h4 className="text-sm font-semibold text-fg">{title}</h4>
        {aside}
      </div>
      {children}
    </section>
  );
}

/** A JSON example with a copy button. */
function Example({ value, label }: { value: unknown; label: string }) {
  const text = json(value);
  return (
    <div className="relative min-w-0 rounded-xl border border-line bg-subtle/60">
      <CopyButton value={text} label={label} className="absolute top-1.5 right-1.5" />
      <pre className="scrollbar-none max-h-72 overflow-auto p-3 pr-10 font-mono text-[12.5px] leading-relaxed text-fg">
        {text}
      </pre>
    </div>
  );
}

/** One name and what it means, as in the parameter and status lists. */
function Term({ name, children }: { name: ReactNode; children: ReactNode }) {
  return (
    <li className="flex items-baseline gap-3 py-1.5 text-sm">
      <span className="w-24 shrink-0 font-mono text-[13px] text-fg">{name}</span>
      <span className="min-w-0 text-fg-muted">{children}</span>
    </li>
  );
}

export function EndpointsTab({
  projectId,
  publicId,
  settings,
  resource,
  operations,
  format,
  onChange,
}: {
  projectId: string;
  publicId: string;
  /** The project's list options; the docs wait for them to show lists right. */
  settings: Pick<ListShape, "paginationStyle" | "responseEnvelope"> | undefined;
  resource: ResourceDetail;
  operations: ResourceOperation[];
  /** The resource's own list format, as edited; null follows the project. */
  format: ListFormat | null;
  onChange: (operations: ResourceOperation[]) => void;
}) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [open, setOpen] = useState<ResourceOperation | null>(null);
  const first = useRecords(projectId, resource.id, { page: 0, size: 1, q: "" }).data?.content[0];
  const sample = sampleOf(resource.fields, first);
  const id = sample[resource.idField];
  const idField = resource.fields.find((field) => field.name === resource.idField);
  const base = mockBaseUrl(publicId);
  const list: ListShape = {
    paginationStyle: settings?.paginationStyle ?? "PAGE",
    responseEnvelope: settings?.responseEnvelope ?? "NONE",
    pageSize: resource.defaultPageSize,
    total: resource.recordCount,
    format,
  };
  const dataOnly = operations.length === 0;

  const toggle = (operation: ResourceOperation, enabled: boolean) =>
    onChange(
      enabled
        ? ROUTE_GROUPS.flatMap((group) => group.operations).filter(
            (candidate) => candidate === operation || operations.includes(candidate),
          )
        : operations.filter((candidate) => candidate !== operation),
    );

  const tryIt = (operation: ResourceOperation) => {
    const body = bodyOf(operation, sample, resource.idField, resource.fields);
    void navigate(`/app/projects/${projectId}/console`, {
      state: {
        request: {
          ...EMPTY_REQUEST,
          method: METHOD_OF[operation],
          path: pathFor(resource.basePath, operation, id),
          body: body ? json(body) : "",
        } satisfies ConsoleRequest,
      },
    });
  };

  const routes = ROUTE_GROUPS.map((group) => (
    <section key={group.key} className="flex flex-col gap-2">
      <h3 className="flex items-baseline gap-2 px-1 text-sm">
        <span className="font-medium text-fg">{t(`resources.crud.groups.${group.key}`)}</span>
        <span className="font-mono text-fg-subtle">
          {group.key === "record" ? `${resource.basePath}/{id}` : resource.basePath}
        </span>
      </h3>
      <ul className="divide-y divide-line overflow-hidden rounded-2xl border border-line bg-surface">
        {group.operations.map((operation) => {
          const enabled = operations.includes(operation);
          const expanded = open === operation;
          const method = METHOD_OF[operation];
          const url = `${base}${pathFor(resource.basePath, operation, id)}`;
          const body = bodyOf(operation, sample, resource.idField, resource.fields);
          return (
            <li key={operation}>
              <div className="flex items-center gap-3 px-4 py-2.5">
                <Switch
                  checked={enabled}
                  onCheckedChange={(next) => toggle(operation, next)}
                  aria-label={t("resources.crud.enable", {
                    operation: t(`resources.operations.${operation}`),
                  })}
                />
                <button
                  type="button"
                  onClick={() => setOpen(expanded ? null : operation)}
                  aria-expanded={expanded}
                  className={cn(
                    "flex min-w-0 flex-1 items-center gap-3 text-left",
                    !enabled && "opacity-50",
                  )}
                >
                  <MethodBadge method={method} className="w-16 justify-center" />
                  <span className="min-w-0 truncate font-mono text-sm text-fg">
                    {routeOf(resource.basePath, operation)}
                  </span>
                  <span className="hidden truncate text-sm text-fg-muted sm:inline">
                    {t(`resources.operations.${operation}`)}
                  </span>
                  {!enabled && (
                    <span className="shrink-0 text-xs text-fg-subtle">
                      {t("resources.crud.disabled")}
                    </span>
                  )}
                </button>
                <button
                  type="button"
                  onClick={() => tryIt(operation)}
                  disabled={!enabled}
                  className="inline-flex h-8 shrink-0 items-center gap-1.5 rounded-lg px-2.5 text-sm text-fg-muted transition-colors hover:bg-subtle hover:text-fg disabled:pointer-events-none disabled:opacity-40"
                >
                  <IconPlay className="size-4" aria-hidden />
                  <span className="hidden md:inline">{t("resources.crud.try")}</span>
                </button>
                <DropdownMenu>
                  <DropdownMenuTrigger
                    aria-label={t("resources.crud.copy")}
                    className="grid size-8 shrink-0 place-items-center rounded-lg text-fg-muted transition-colors hover:bg-subtle hover:text-fg data-[state=open]:bg-subtle"
                  >
                    <IconCopy className="size-4" aria-hidden />
                  </DropdownMenuTrigger>
                  <DropdownMenuContent align="end">
                    <DropdownMenuItem
                      onSelect={() => void copy(url, t("resources.crud.copiedUrl"))}
                    >
                      {t("resources.crud.copyUrl")}
                    </DropdownMenuItem>
                    <DropdownMenuItem
                      onSelect={() =>
                        void copy(curlOf(method, url, body), t("resources.crud.copiedCurl"))
                      }
                    >
                      {t("resources.crud.copyCurl")}
                    </DropdownMenuItem>
                  </DropdownMenuContent>
                </DropdownMenu>
                <button
                  type="button"
                  onClick={() => setOpen(expanded ? null : operation)}
                  aria-label={t(expanded ? "resources.crud.collapse" : "resources.crud.expand")}
                  className="grid size-8 shrink-0 place-items-center rounded-lg text-fg-subtle transition-colors hover:bg-subtle hover:text-fg"
                >
                  <IconChevronDown
                    className={cn("size-4 transition-transform", expanded && "rotate-180")}
                    aria-hidden
                  />
                </button>
              </div>

              {expanded && (
                <div className="grid gap-6 border-t border-line bg-canvas/40 px-4 py-4 lg:grid-cols-2">
                  <div className="flex min-w-0 flex-col gap-5">
                    <p className="text-sm text-fg-muted">
                      {t(`resources.crud.descriptions.${operation}`)}
                    </p>
                    {(isOnRecord(operation) || operation === "LIST") && (
                      <Block title={t("resources.crud.params")}>
                        <ul className="flex flex-col">
                          {isOnRecord(operation) ? (
                            <Term name="id">
                              {t("resources.crud.idParam", {
                                field: resource.idField,
                                type: t(`resources.types.${idField?.type ?? "STRING"}`),
                              })}
                            </Term>
                          ) : (
                            listParamsOf(resource.fields, resource.idField, list).map((param) => (
                              <Term key={param.key} name={param.name}>
                                {t(`resources.crud.query.${param.key}`, {
                                  example: param.example,
                                })}
                              </Term>
                            ))
                          )}
                        </ul>
                      </Block>
                    )}
                    <Block title={t("resources.crud.statuses")}>
                      <ul className="flex flex-col">
                        {STATUSES[operation].map((status) => (
                          <Term
                            key={status}
                            name={
                              <span className={status < 300 ? "text-success" : "text-danger"}>
                                {status}
                              </span>
                            }
                          >
                            {operation === "LIST"
                              ? list.format?.envelope
                                ? t("resources.crud.status.listShaped")
                                : !list.format && list.responseEnvelope === "DATA_META"
                                  ? t("resources.crud.status.listMeta")
                                  : t("resources.crud.status.list", {
                                      header: pagingHeaderOf(styleOf(list)),
                                    })
                              : t(`resources.crud.status.${status}`)}
                          </Term>
                        ))}
                        <Term name={<span className="text-fg-subtle">405</span>}>
                          {t("resources.crud.status.405")}
                        </Term>
                      </ul>
                    </Block>
                  </div>
                  <div className="flex min-w-0 flex-col gap-5">
                    {hasBody(operation) && body && (
                      <Block title={t("resources.crud.body")}>
                        <Example value={body} label={t("resources.crud.copyBody")} />
                      </Block>
                    )}
                    <Block
                      title={t("resources.crud.response", {
                        status: STATUSES[operation][0],
                      })}
                    >
                      {operation === "DELETE" ? (
                        <p className="text-sm text-fg-muted">{t("resources.crud.noBody")}</p>
                      ) : (
                        <Example
                          value={responseOf(operation, sample, list)}
                          label={t("resources.crud.copyResponse")}
                        />
                      )}
                    </Block>
                  </div>
                </div>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  ));

  return (
    <div className="flex flex-col gap-6">
      <UseChoice
        dataOnly={dataOnly}
        basePath={resource.basePath}
        onChange={(next) => onChange(next ? [] : [...ALL_OPERATIONS])}
      />
      {dataOnly ? <DataOnlyNote projectId={projectId} /> : routes}
      <ReadBy projectId={projectId} readBy={resource.readBy} />
    </div>
  );
}

/** How the resource is used: with routes of its own, or as data its endpoints read. */
function UseChoice({
  dataOnly,
  basePath,
  onChange,
}: {
  dataOnly: boolean;
  basePath: string;
  onChange: (dataOnly: boolean) => void;
}) {
  const { t } = useTranslation();
  const options = [
    { key: "api", selected: !dataOnly, Icon: NavEndpoints, value: false },
    { key: "data", selected: dataOnly, Icon: TabData, value: true },
  ] as const;
  return (
    <fieldset className="flex flex-col gap-2">
      <legend className="sr-only">{t("resources.use.title")}</legend>
      <div className="grid gap-2 sm:grid-cols-2">
        {options.map(({ key, selected, Icon, value }) => (
          <label
            key={key}
            className={cn(
              "flex cursor-pointer items-start gap-3 rounded-xl border px-4 py-3.5 transition-colors",
              "has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-brand",
              selected ? "border-brand bg-brand-soft/40" : "border-line hover:border-line-strong",
            )}
          >
            <input
              type="radio"
              name="resource-use"
              checked={selected}
              onChange={() => onChange(value)}
              className="sr-only"
            />
            <Icon
              className={cn(
                "mt-0.5 size-[18px] shrink-0",
                selected ? "text-brand-text" : "text-fg-subtle",
              )}
              aria-hidden
            />
            <span className="flex min-w-0 flex-col gap-0.5">
              <span className="text-sm font-medium text-fg">{t(`resources.use.${key}.label`)}</span>
              <span className="text-xs text-fg-muted">
                {t(`resources.use.${key}.description`, { path: basePath })}
              </span>
            </span>
          </label>
        ))}
      </div>
    </fieldset>
  );
}

/** What a resource without routes is for, and where to read it from. */
function DataOnlyNote({ projectId }: { projectId: string }) {
  const { t } = useTranslation();
  return (
    <div className="flex flex-col gap-3 rounded-2xl border border-dashed border-line-strong px-5 py-5">
      <p className="text-sm font-medium text-fg">{t("resources.use.dataOnlyTitle")}</p>
      <ol className="flex list-decimal flex-col gap-1.5 pl-5 text-sm text-fg-muted marker:text-fg-subtle">
        <li>{t("resources.use.steps.endpoint")}</li>
        <li>{t("resources.use.steps.source")}</li>
        <li>{t("resources.use.steps.shape")}</li>
      </ol>
      <Link
        to={`/app/projects/${projectId}/endpoints`}
        className="w-fit text-sm font-medium text-brand hover:underline"
      >
        {t("resources.use.goToEndpoints")}
      </Link>
    </div>
  );
}

/** The endpoints whose responses read the resource, each a link to it. */
function ReadBy({ projectId, readBy }: { projectId: string; readBy: string[] }) {
  const { t } = useTranslation();
  const endpoints = useEndpoints(projectId).data?.content ?? [];
  if (readBy.length === 0) return null;
  return (
    <section className="flex flex-col gap-2">
      <h3 className="px-1 text-sm font-medium text-fg">{t("resources.use.readBy")}</h3>
      <ul className="divide-y divide-line overflow-hidden rounded-2xl border border-line bg-surface">
        {readBy.map((route) => {
          const [sent = "GET", ...rest] = route.split(" ");
          const method = HTTP_METHODS.find((candidate) => candidate === sent) ?? "GET";
          const path = rest.join(" ");
          const endpoint = endpoints.find(
            (candidate) => candidate.method === method && candidate.pathTemplate === path,
          );
          const content = (
            <>
              <MethodBadge method={method} className="w-16 justify-center" />
              <span className="min-w-0 truncate font-mono text-sm text-fg">{path}</span>
              {endpoint && (
                <span className="ml-auto hidden truncate text-sm text-fg-muted sm:inline">
                  {endpoint.name}
                </span>
              )}
            </>
          );
          return (
            <li key={route}>
              {endpoint ? (
                <Link
                  to={`/app/projects/${projectId}/endpoints/${endpoint.id}`}
                  className="flex items-center gap-3 px-4 py-2.5 transition-colors hover:bg-subtle/60"
                >
                  {content}
                </Link>
              ) : (
                <div className="flex items-center gap-3 px-4 py-2.5">{content}</div>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
}
