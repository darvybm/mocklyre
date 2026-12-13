import { useId } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { Input } from "@/components/ui/Input";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Select } from "@/components/ui/Select";
import { CodeEditor, type Variable } from "@/features/endpoints/editor/CodeEditor";
import { cn } from "@/lib/cn";

import {
  defaultParams,
  formatProblem,
  PAGINATION_STYLES,
  pretty,
  renderTemplate,
  sampleValues,
  suggestedEnvelope,
  VALUES_OF,
  type ListFormat,
  type PaginationStyle,
} from "./list-format";

/**
 * How the resource's lists look: as the project says, or its own paging, parameter names and body
 * around the records, with a preview built from a sample record.
 */
export function ListFormatEditor({
  projectId,
  project,
  format,
  sample,
  pageSize,
  total,
  onChange,
}: {
  projectId: string;
  /** The project's style and envelope, which the resource follows without a format. */
  project: { paginationStyle: PaginationStyle; responseEnvelope: "NONE" | "DATA_META" } | undefined;
  format: ListFormat | null;
  sample: Record<string, unknown>;
  pageSize: number;
  total: number;
  onChange: (format: ListFormat | null) => void;
}) {
  const { t } = useTranslation();
  const id = useId();
  const style = format?.paginationStyle ?? project?.paginationStyle ?? "PAGE";
  const defaults = defaultParams(style);
  const problem = formatProblem(format);
  const variables: Variable[] = [
    { name: "items", detail: t("resources.listFormat.vars.items") },
    ...VALUES_OF[style].map((name) => ({
      name,
      detail: t(`resources.listFormat.vars.${name}`),
    })),
  ];
  const preview =
    format?.envelope && problem !== "envelope"
      ? pretty(
          renderTemplate(format.envelope, {
            ...sampleValues(style, pageSize, total),
            items: [sample],
          }),
        )
      : null;

  return (
    <div className="flex flex-col gap-4">
      <div className="w-fit">
        <SegmentedControl
          legend={t("resources.listFormat.title")}
          name={`${id}-mode`}
          value={format ? "own" : "project"}
          options={[
            { value: "project", label: t("resources.listFormat.project") },
            { value: "own", label: t("resources.listFormat.own") },
          ]}
          onChange={(next) =>
            onChange(next === "project" ? null : { paginationStyle: style, envelope: null })
          }
        />
      </div>

      {!format ? (
        <div className="flex flex-col gap-1 text-sm">
          {project && (
            <span className="text-fg-muted">
              {t(`settings.responses.paginations.${project.paginationStyle}`)}
              <br />
              {t(`settings.responses.envelopes.${project.responseEnvelope}`)}
            </span>
          )}
          <Link
            to={`/app/projects/${projectId}/settings#responses`}
            className="w-fit font-medium text-brand hover:underline"
          >
            {t("resources.settings.changeInProject")}
          </Link>
        </div>
      ) : (
        <div className="flex flex-col gap-4">
          <div className="grid gap-3 sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)]">
            <label className="flex flex-col gap-1.5">
              <span className="text-xs font-medium text-fg-muted">
                {t("resources.listFormat.paging")}
              </span>
              <Select
                aria-label={t("resources.listFormat.paging")}
                value={style}
                onValueChange={(value) => onChange({ ...format, paginationStyle: value })}
                options={PAGINATION_STYLES.map((option) => ({
                  value: option,
                  label: t(`settings.responses.paginations.${option}`),
                }))}
                className="rounded-xl"
              />
            </label>

            <label className="flex flex-col gap-1.5" htmlFor={`${id}-start`}>
              <span className="text-xs font-medium text-fg-muted">
                {t(`resources.listFormat.start.${style}`)}
              </span>
              <Input
                id={`${id}-start`}
                value={format.startParam ?? ""}
                placeholder={defaults.start}
                onChange={(event) =>
                  onChange({ ...format, startParam: event.target.value || null })
                }
                spellCheck={false}
                autoComplete="off"
                aria-invalid={problem === "param" || undefined}
                className="h-10 rounded-xl font-mono text-sm"
              />
            </label>
            <label className="flex flex-col gap-1.5" htmlFor={`${id}-size`}>
              <span className="text-xs font-medium text-fg-muted">
                {t("resources.listFormat.size")}
              </span>
              <Input
                id={`${id}-size`}
                value={format.sizeParam ?? ""}
                placeholder={defaults.size}
                onChange={(event) => onChange({ ...format, sizeParam: event.target.value || null })}
                spellCheck={false}
                autoComplete="off"
                aria-invalid={problem === "param" || undefined}
                className="h-10 rounded-xl font-mono text-sm"
              />
            </label>
          </div>
          {problem === "param" && (
            <p className="-mt-2 text-xs text-danger">{t("resources.listFormat.paramProblem")}</p>
          )}

          <div className="flex flex-col gap-2">
            <span className="text-xs font-medium text-fg-muted">
              {t("resources.listFormat.body")}
            </span>
            <div className="w-fit">
              <SegmentedControl
                legend={t("resources.listFormat.body")}
                name={`${id}-body`}
                value={format.envelope ? "custom" : "plain"}
                options={[
                  { value: "plain", label: t("resources.listFormat.plain") },
                  { value: "custom", label: t("resources.listFormat.custom") },
                ]}
                onChange={(next) =>
                  onChange({
                    ...format,
                    envelope: next === "plain" ? null : suggestedEnvelope(style),
                  })
                }
              />
            </div>
            {!format.envelope ? (
              <p className="text-xs text-fg-muted">{t("resources.listFormat.plainHelp")}</p>
            ) : (
              <>
                <p className="text-xs text-fg-muted">
                  {t("resources.listFormat.customHelp", { items: "{{items}}" })}
                </p>
                <div className="grid items-start gap-3 lg:grid-cols-2">
                  <div
                    className={cn(
                      "overflow-hidden rounded-xl border",
                      problem === "envelope" ? "border-danger" : "border-line",
                    )}
                  >
                    <CodeEditor
                      value={format.envelope}
                      onChange={(envelope) => onChange({ ...format, envelope })}
                      language="json"
                      errorMessage={t("editor.body.invalidHere")}
                      variables={variables}
                      label={t("resources.listFormat.body")}
                      invalid={problem === "envelope"}
                    />
                  </div>
                  {preview && (
                    <div className="flex flex-col gap-1.5">
                      <span className="text-xs font-medium text-fg-muted">
                        {t("resources.listFormat.preview")}
                      </span>
                      <pre className="scrollbar-none max-h-64 overflow-auto rounded-xl border border-line bg-subtle/60 p-3 font-mono text-[12.5px] leading-relaxed text-fg">
                        {preview}
                      </pre>
                    </div>
                  )}
                </div>
              </>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
