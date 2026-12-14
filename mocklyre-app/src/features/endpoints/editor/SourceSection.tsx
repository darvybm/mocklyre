import type { TFunction } from "i18next";
import { useId } from "react";
import { Controller, useFieldArray, useFormContext, useWatch } from "react-hook-form";
import { useTranslation } from "react-i18next";
import { Link, useParams } from "react-router";

import { IconClose, IconPlus } from "@/components/icons";
import { HelpHint } from "@/components/ui/HelpHint";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Select } from "@/components/ui/Select";
import { useProject } from "@/features/projects/api";
import { useRecords, useResource, useResources } from "@/features/resources/api";
import { pretty, renderTemplate, sampleValues, VALUES_OF } from "@/features/resources/list-format";
import { responseOf, sampleOf } from "@/features/resources/resource-routes";
import { cn } from "@/lib/cn";

import { CodeEditor, type Variable } from "./CodeEditor";
import {
  onRecord,
  pathParams,
  saves,
  SOURCE_ACTIONS,
  SOURCE_STATUS,
  type EndpointFormValues,
  type SourceAction,
  type SourceFormValues,
} from "./endpoint-form";

/** Request variables to suggest: the path's parameters first, then the usual ones. */
function requestVariables(params: string[], t: TFunction): Variable[] {
  return [
    ...params.map((param) => ({
      name: `request.path.${param}`,
      detail: t("editor.body.vars.path"),
    })),
    { name: "request.query.id", detail: t("editor.body.vars.query") },
    { name: "request.header.X-User-Id", detail: t("editor.body.vars.header") },
    { name: "request.body.id", detail: t("editor.body.vars.body") },
  ];
}

/** Select value while nothing is chosen: a select cannot hold an empty one. */
const NONE = "__none__";

/** Small label over a control, as the response editor shows them. */
function Label({ children, hint }: { children: string; hint?: string }) {
  return (
    <span className="flex items-center gap-2 text-xs font-medium text-fg-muted">
      {children}
      {hint && <HelpHint label={children}>{hint}</HelpHint>}
    </span>
  );
}

/** Variables that insert at the end of a text field with one click. */
function VariableChips({
  variables,
  onPick,
}: {
  variables: Variable[];
  onPick: (variable: string) => void;
}) {
  const { t } = useTranslation();
  return (
    <div className="flex flex-wrap gap-1.5">
      {variables.map(({ name }) => (
        <button
          key={name}
          type="button"
          onClick={() => onPick(`{{${name}}}`)}
          title={t("editor.body.insert")}
          className="rounded-full border border-line px-2.5 py-1 font-mono text-[11px] text-fg-muted transition-colors hover:border-brand hover:bg-brand-soft/40 hover:text-brand-text"
        >
          {`{{${name}}}`}
        </button>
      ))}
    </div>
  );
}

/**
 * Where the response takes its data: a resource of the project and what to do with its records
 * (list, read, create, change or delete one), which record, which fields it returns and, when it
 * saves, which values. Below, the shape of the answer with a preview from a real record.
 */
export function SourceSection({
  index,
  errorOf,
}: {
  index: number;
  errorOf: (path: string) => string | undefined;
}) {
  const { t } = useTranslation();
  const id = useId();
  const { projectId = "" } = useParams();
  const { control, setValue, register } = useFormContext<EndpointFormValues>();
  const at = `responses.${index}.source` as const;
  const [source, path, statusCode] = useWatch({
    control,
    name: [at, "pathTemplate", `responses.${index}.statusCode`],
  });
  const filters = useFieldArray({ control, name: `${at}.filters` });
  const resources = useResources(projectId).data ?? [];
  const summary = resources.find((resource) => resource.basePath === source.resourcePath);
  const resource = useResource(projectId, summary?.id).data;
  const project = useProject(projectId).data;
  const first = useRecords(
    projectId,
    summary?.id ?? "",
    { page: 0, size: 1, q: "" },
    summary !== undefined,
  ).data?.content[0];
  const fields = resource?.fields ?? [];
  const params = pathParams(path);
  const action = source.action;
  const set = (patch: Partial<SourceFormValues>) =>
    setValue(at, { ...source, ...patch }, { shouldDirty: true, shouldValidate: true });

  // A record to show what the answer looks like: a real one, only with the fields it returns.
  const full = sampleOf(fields, first);
  const sample =
    source.fields.length === 0
      ? full
      : Object.fromEntries(source.fields.map((field) => [field, full[field]]));
  const listShape = {
    paginationStyle: project?.settings.paginationStyle ?? "PAGE",
    responseEnvelope: project?.settings.responseEnvelope ?? "NONE",
    pageSize: resource?.defaultPageSize ?? 20,
    total: resource?.recordCount ?? 0,
    format: resource?.listFormat ?? null,
  } as const;
  const style = listShape.format?.paginationStyle ?? listShape.paginationStyle;
  const shapeVariables: Variable[] =
    action === "LIST"
      ? [
          { name: "items", detail: t("resources.listFormat.vars.items") },
          ...VALUES_OF[style].map((name) => ({
            name,
            detail: t(`resources.listFormat.vars.${name}`),
          })),
        ]
      : [
          { name: "item", detail: t("editor.source.vars.item") },
          ...fields.slice(0, 4).map((field) => ({
            name: `item.${field.name}`,
            detail: t("editor.source.vars.field"),
          })),
        ];
  const preview = !resource
    ? null
    : source.shapeMode === "custom" && source.shape.trim()
      ? pretty(
          renderTemplate(
            source.shape,
            action === "LIST"
              ? {
                  ...sampleValues(style, listShape.pageSize, listShape.total),
                  items: [sample],
                }
              : { item: sample },
          ),
        )
      : statusCode === 204
        ? null
        : JSON.stringify(
            action === "LIST" ? responseOf("LIST", sample, listShape) : sample,
            null,
            2,
          );

  const chooseAction = (next: SourceAction) => {
    // The status follows the action while it is still one an action gives.
    if (Object.values(SOURCE_STATUS).includes(statusCode)) {
      setValue(`responses.${index}.statusCode`, SOURCE_STATUS[next], { shouldDirty: true });
    }
    const param = params[params.length - 1];
    const key =
      onRecord(next) && source.key.trim() === "" && param
        ? `{{request.path.${param}}}`
        : source.key;
    set({ action: next, key });
  };

  const toggleField = (name: string) =>
    set({
      fields: source.fields.includes(name)
        ? source.fields.filter((field) => field !== name)
        : fields
            .map((field) => field.name)
            .filter((field) => field === name || source.fields.includes(field)),
    });

  return (
    <div className="flex flex-col gap-6">
      {/* The resource and what to do with it. */}
      <div className="grid gap-3 sm:grid-cols-2">
        <label className="flex flex-col gap-1.5">
          <Label>{t("editor.source.resource")}</Label>
          <Controller
            control={control}
            name={`${at}.resourcePath`}
            render={({ field }) => (
              <Select
                aria-label={t("editor.source.resource")}
                value={field.value || NONE}
                onValueChange={(value) => {
                  if (value !== NONE) set({ resourcePath: value, fields: [], filters: [] });
                }}
                options={[
                  ...(field.value ? [] : [{ value: NONE, label: t("editor.source.pickResource") }]),
                  ...resources.map((option) => ({
                    value: option.basePath,
                    label: `${option.name} (${option.basePath})`,
                  })),
                ]}
                className={cn("rounded-xl", errorOf(`${at}.resourcePath`) && "border-danger")}
              />
            )}
          />
          {errorOf(`${at}.resourcePath`) && (
            <span className="text-xs text-danger">{errorOf(`${at}.resourcePath`)}</span>
          )}
          {resources.length === 0 && (
            <span className="text-xs text-fg-muted">
              {t("editor.source.noResources")}{" "}
              <Link
                to={`/app/projects/${projectId}/resources`}
                className="font-medium text-brand hover:underline"
              >
                {t("editor.source.createResource")}
              </Link>
            </span>
          )}
        </label>
        <label className="flex flex-col gap-1.5">
          <Label>{t("editor.source.action")}</Label>
          <Select
            aria-label={t("editor.source.action")}
            value={action}
            onValueChange={chooseAction}
            options={SOURCE_ACTIONS.map((option) => ({
              value: option,
              label: t(`editor.source.actions.${option}`),
            }))}
            className="rounded-xl"
          />
        </label>
      </div>
      <p className="-mt-3 text-sm text-fg-muted">{t(`editor.source.explain.${action}`)}</p>

      {/* Which record, for the actions on one. */}
      {onRecord(action) && (
        <div className="flex flex-col gap-2">
          <Label hint={t("editor.source.keyHelp", { field: resource?.idField ?? "id" })}>
            {t("editor.source.key", { field: resource?.idField ?? "id" })}
          </Label>
          <input
            {...register(`${at}.key`)}
            spellCheck={false}
            autoComplete="off"
            placeholder="{{request.path.id}}"
            aria-invalid={Boolean(errorOf(`${at}.key`)) || undefined}
            className={cn(
              "h-10 rounded-xl border bg-surface px-3 font-mono text-sm outline-none focus:border-brand",
              errorOf(`${at}.key`) ? "border-danger" : "border-line",
            )}
          />
          {errorOf(`${at}.key`) && (
            <span className="text-xs text-danger">{errorOf(`${at}.key`)}</span>
          )}
          <VariableChips
            variables={requestVariables(params, t)}
            onPick={(variable) => set({ key: variable })}
          />
        </div>
      )}

      {/* Which records, for a list. */}
      {action === "LIST" && (
        <div className="flex flex-col gap-2">
          <Label hint={t("editor.source.filtersHelp")}>{t("editor.source.filters")}</Label>
          {filters.fields.length === 0 ? (
            <p className="text-sm text-fg-subtle">{t("editor.source.allRecords")}</p>
          ) : (
            <ul className="flex flex-col gap-2">
              {filters.fields.map((filter, at2) => (
                <li key={filter.id} className="flex items-center gap-2">
                  <Controller
                    control={control}
                    name={`${at}.filters.${at2}.field`}
                    render={({ field }) => (
                      <Select
                        aria-label={t("editor.source.filterField")}
                        value={field.value || NONE}
                        onValueChange={(value) => value !== NONE && field.onChange(value)}
                        options={[
                          ...(field.value
                            ? []
                            : [{ value: NONE, label: t("editor.source.pickField") }]),
                          ...fields.map((option) => ({ value: option.name, label: option.name })),
                        ]}
                        className={cn(
                          "w-44 shrink-0 rounded-xl font-mono",
                          errorOf(`${at}.filters.${at2}.field`) && "border-danger",
                        )}
                      />
                    )}
                  />
                  <span className="text-sm text-fg-subtle">=</span>
                  <input
                    {...register(`${at}.filters.${at2}.value`)}
                    aria-label={t("editor.source.filterValue")}
                    spellCheck={false}
                    autoComplete="off"
                    placeholder={
                      params[0] ? `{{request.path.${params[0]}}}` : "{{request.query.status}}"
                    }
                    className="h-10 min-w-0 flex-1 rounded-xl border border-line bg-surface px-3 font-mono text-sm outline-none focus:border-brand"
                  />
                  <button
                    type="button"
                    onClick={() => filters.remove(at2)}
                    aria-label={t("editor.source.removeFilter")}
                    className="grid size-9 shrink-0 place-items-center rounded-lg text-fg-subtle transition-colors hover:bg-subtle hover:text-fg"
                  >
                    <IconClose className="size-4" aria-hidden />
                  </button>
                </li>
              ))}
            </ul>
          )}
          {filters.fields.length < 10 && (
            <button
              type="button"
              disabled={!resource}
              onClick={() =>
                filters.append({
                  field: "",
                  value: params[0] ? `{{request.path.${params[0]}}}` : "",
                })
              }
              className="inline-flex w-fit items-center gap-1.5 rounded-lg px-2 py-1 text-sm font-medium text-fg-muted transition-colors hover:bg-subtle hover:text-fg disabled:opacity-40"
            >
              <IconPlus className="size-4" aria-hidden />
              {t("editor.source.addFilter")}
            </button>
          )}
        </div>
      )}

      {/* The values it saves. */}
      {saves(action) && (
        <div className="flex flex-col gap-2">
          <Label hint={t("editor.source.changesHelp")}>{t("editor.source.changes")}</Label>
          <div className="w-fit">
            <SegmentedControl
              legend={t("editor.source.changes")}
              name={`${id}-changes`}
              value={source.changesMode}
              onChange={(value) => set({ changesMode: value })}
              options={[
                { value: "request", label: t("editor.source.fromRequest") },
                { value: "custom", label: t("editor.source.custom") },
              ]}
            />
          </div>
          {source.changesMode === "custom" && (
            <Controller
              control={control}
              name={`${at}.changes`}
              render={({ field }) => (
                <div
                  className={cn(
                    "overflow-hidden rounded-xl border",
                    errorOf(`${at}.changes`) ? "border-danger" : "border-line",
                  )}
                >
                  <CodeEditor
                    value={field.value}
                    onChange={field.onChange}
                    onBlur={field.onBlur}
                    language="json"
                    errorMessage={t("editor.body.invalidHere")}
                    variables={[
                      ...requestVariables(params, t),
                      { name: "now", detail: t("editor.body.vars.now") },
                      { name: "uuid", detail: t("editor.body.vars.uuid") },
                    ]}
                    label={t("editor.source.changes")}
                    invalid={Boolean(errorOf(`${at}.changes`))}
                  />
                </div>
              )}
            />
          )}
        </div>
      )}

      {/* The fields it returns. */}
      {resource && fields.length > 0 && (
        <div className="flex flex-col gap-2">
          <Label hint={t("editor.source.fieldsHelp")}>{t("editor.source.fields")}</Label>
          <div className="flex flex-wrap gap-1.5">
            {fields.map((field) => {
              const on = source.fields.length === 0 || source.fields.includes(field.name);
              return (
                <button
                  key={field.name}
                  type="button"
                  aria-pressed={source.fields.includes(field.name)}
                  onClick={() => toggleField(field.name)}
                  className={cn(
                    "rounded-full border px-2.5 py-1 font-mono text-xs transition-colors",
                    source.fields.includes(field.name)
                      ? "border-brand bg-brand-soft/40 text-brand-text"
                      : on
                        ? "border-line text-fg-muted hover:border-line-strong"
                        : "border-line text-fg-subtle line-through hover:border-line-strong",
                  )}
                >
                  {field.name}
                </button>
              );
            })}
          </div>
          <p className="text-xs text-fg-subtle">
            {source.fields.length === 0
              ? t("editor.source.allFields")
              : t("editor.source.someFields", { count: source.fields.length })}
          </p>
        </div>
      )}

      {/* The shape of the answer, and what it looks like. */}
      <div className="flex flex-col gap-3 border-t border-line pt-5">
        <Label hint={t("editor.source.shapeHelp")}>{t("editor.source.shape")}</Label>
        <div className="w-fit">
          <SegmentedControl
            legend={t("editor.source.shape")}
            name={`${id}-shape`}
            value={source.shapeMode}
            onChange={(value) => {
              const starter =
                action === "LIST"
                  ? `{\n  "data": {{items}},\n  "total": {{total}}\n}`
                  : `{\n  "data": {{item}}\n}`;
              set({
                shapeMode: value,
                shape: value === "custom" && source.shape.trim() === "" ? starter : source.shape,
              });
            }}
            options={[
              { value: "resource", label: t("editor.source.asResource") },
              { value: "custom", label: t("editor.source.custom") },
            ]}
          />
        </div>
        {source.shapeMode === "custom" && (
          <Controller
            control={control}
            name={`${at}.shape`}
            render={({ field }) => (
              <div
                className={cn(
                  "overflow-hidden rounded-xl border",
                  errorOf(`${at}.shape`) ? "border-danger" : "border-line",
                )}
              >
                <CodeEditor
                  value={field.value}
                  onChange={field.onChange}
                  onBlur={field.onBlur}
                  language="json"
                  errorMessage={t("editor.body.invalidHere")}
                  variables={[...shapeVariables, ...requestVariables(params, t)]}
                  label={t("editor.source.shape")}
                  invalid={Boolean(errorOf(`${at}.shape`))}
                />
              </div>
            )}
          />
        )}
        {source.shapeMode === "custom" && (
          <VariableChips
            variables={shapeVariables}
            onPick={(variable) =>
              set({ shape: source.shape.trim() ? `${source.shape}${variable}` : variable })
            }
          />
        )}
        {preview !== null && (
          <div className="flex flex-col gap-1.5">
            <span className="text-xs font-medium text-fg-muted">
              {t(first ? "editor.source.previewReal" : "editor.source.preview")}
            </span>
            <pre className="scrollbar-none max-h-72 overflow-auto rounded-xl border border-line bg-subtle/60 p-3 font-mono text-[12.5px] leading-relaxed text-fg">
              {preview}
            </pre>
          </div>
        )}
        {statusCode === 204 && (
          <p className="text-xs text-fg-subtle">{t("editor.source.noContent")}</p>
        )}
      </div>
    </div>
  );
}
