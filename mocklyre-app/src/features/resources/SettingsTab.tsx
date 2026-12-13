import { useId, useState } from "react";
import { useTranslation } from "react-i18next";

import { IconDelete, IconKey, IconSend, IconWarning, TabBehavior } from "@/components/icons";
import { Button } from "@/components/ui/Button";
import { Dialog, DialogClose, DialogContent } from "@/components/ui/Dialog";
import { HelpHint } from "@/components/ui/HelpHint";
import { Input } from "@/components/ui/Input";
import { Select } from "@/components/ui/Select";
import { Switch } from "@/components/ui/Switch";
import { FAILURE_CODES, reasonOf } from "@/features/endpoints/editor/constants";
import { DestinationsGroup } from "@/features/connectors/DestinationsGroup";
import { IconPicker } from "@/features/projects/AppearancePickers";
import type { Project } from "@/features/projects/api";
import { SettingRow, SettingsGroup } from "@/features/settings/SettingsSection";
import { NumberInput } from "@/components/ui/NumberInput";
import { cn } from "@/lib/cn";
import { useUndoToast } from "@/features/snapshots/use-undo";

import { useRecords, useReplaceRecords, type ResourceDetail } from "./api";
import { ListFormatEditor } from "./ListFormatEditor";
import { sampleOf } from "./resource-routes";
import type { ResourceField } from "./resource-fields";
import {
  MAX_DELAY_MS,
  MAX_PAGE_SIZE,
  idCandidates,
  metaProblems,
  type ResourceMeta,
} from "./resource-settings";
import { RESOURCE_ICONS, resourceIconKeyFor } from "./resource-visuals";

/** Select value while no field identifies records: a select cannot hold an empty one. */
const NO_ID = "__none__";

const Row = SettingRow;

const Problem = ({ children }: { children: string }) => (
  <p className="mt-1.5 text-xs text-danger">{children}</p>
);

export function SettingsTab({
  projectId,
  project,
  resource,
  meta,
  fields,
  showErrors,
  onChange,
  onDelete,
}: {
  projectId: string;
  project: Project | undefined;
  resource: ResourceDetail;
  meta: ResourceMeta;
  fields: ResourceField[];
  showErrors: boolean;
  onChange: (patch: Partial<ResourceMeta>) => void;
  onDelete: () => void;
}) {
  const { t } = useTranslation();
  const id = useId();
  const [emptying, setEmptying] = useState(false);
  const replace = useReplaceRecords(projectId, resource.id);
  const undo = useUndoToast(projectId);
  const problems = metaProblems(meta, fields);
  const shown = (key: keyof typeof problems) => (showErrors || key !== "name") && problems[key];
  const candidates = idCandidates(fields);
  const idType = candidates.find((field) => field.name === meta.idField)?.type;
  const projectDelay = project?.settings.defaultDelayMs ?? 0;
  const inherits = meta.delayMinMs === null && meta.delayMaxMs === null;
  const delayMin = meta.delayMinMs ?? projectDelay;
  const delayMax = meta.delayMaxMs ?? delayMin;
  // A fixed latency is a range whose ends are equal; the mode starts from the saved values.
  const [delayMode, setDelayMode] = useState<"fixed" | "random">(
    delayMin === delayMax ? "fixed" : "random",
  );
  const switchDelayMode = (next: "fixed" | "random") => {
    setDelayMode(next);
    if (next === "fixed") {
      onChange({ delayMinMs: delayMin, delayMaxMs: delayMin });
    } else if (delayMin === delayMax) {
      onChange({ delayMaxMs: Math.min(MAX_DELAY_MS, delayMin + 300) });
    }
  };
  const IconOf = RESOURCE_ICONS[resourceIconKeyFor({ icon: meta.icon })];
  const pathChanged = meta.basePath !== resource.basePath;
  const first = useRecords(projectId, resource.id, { page: 0, size: 1, q: "" }).data?.content[0];
  const sample = sampleOf(fields, first);

  return (
    <div className="flex flex-col gap-8">
      <SettingsGroup
        id="identity"
        icon={IconOf}
        title={t("resources.settings.identity")}
        description={t("resources.settings.identityDescription")}
      >
        <div className="flex flex-col gap-5">
          <Row label={t("resources.settings.name")} htmlFor={`${id}-name`}>
            <Input
              id={`${id}-name`}
              value={meta.name}
              maxLength={100}
              onChange={(event) => onChange({ name: event.target.value })}
              aria-invalid={shown("name")}
            />
            {shown("name") && <Problem>{t("errors.required")}</Problem>}
          </Row>
          <Row label={t("resources.settings.icon")}>
            <IconPicker
              value={resourceIconKeyFor({ icon: meta.icon })}
              onChange={(icon) => onChange({ icon })}
              name={`${id}-icon`}
            />
          </Row>
          <Row
            label={t("resources.settings.basePath")}
            htmlFor={`${id}-path`}
            hint={
              <HelpHint label={t("resources.settings.basePath")}>
                {t("resources.settings.basePathHelp")}
              </HelpHint>
            }
          >
            <Input
              id={`${id}-path`}
              value={meta.basePath}
              spellCheck={false}
              autoComplete="off"
              maxLength={255}
              onChange={(event) => onChange({ basePath: event.target.value })}
              aria-invalid={shown("basePath")}
              className="font-mono"
            />
            {shown("basePath") ? (
              <Problem>{t("resources.create.invalidPath")}</Problem>
            ) : (
              pathChanged && (
                <p className="mt-1.5 flex items-start gap-1.5 text-xs text-warning">
                  <IconWarning className="mt-px size-3.5 shrink-0" aria-hidden />
                  {t("resources.settings.pathChanged", { path: resource.basePath })}
                </p>
              )
            )}
          </Row>
        </div>
      </SettingsGroup>

      <SettingsGroup
        id="ids"
        icon={IconKey}
        title={t("resources.settings.ids")}
        description={t("resources.settings.idsHelp")}
      >
        <div className="flex flex-col gap-5">
          <Row label={t("resources.settings.idField")} htmlFor={`${id}-id`}>
            <Select
              id={`${id}-id`}
              value={idType ? meta.idField : NO_ID}
              onValueChange={(idField) => {
                if (idField !== NO_ID) onChange({ idField });
              }}
              options={[
                ...(idType ? [] : [{ value: NO_ID, label: t("resources.settings.pickIdField") }]),
                ...candidates.map((field) => ({
                  value: field.name,
                  label: `${field.name}  ${t(`resources.types.${field.type}`)}`,
                })),
              ]}
            />
            {shown("idField") && <Problem>{t("resources.settings.idFieldMissing")}</Problem>}
          </Row>
          <Row label={t("resources.settings.onCreate")}>
            <p className="text-sm text-fg-muted">
              {idType === "INTEGER"
                ? t("resources.settings.strategies.increment")
                : t("resources.settings.strategies.uuid")}
            </p>
          </Row>
        </div>
      </SettingsGroup>

      <SettingsGroup
        id="lists"
        icon={TabBehavior}
        title={t("resources.settings.lists")}
        description={t("resources.settings.listsDescription")}
      >
        <div className="flex flex-col gap-5">
          <Row
            label={t("resources.settings.defaultPageSize")}
            htmlFor={`${id}-size`}
            hint={
              <HelpHint label={t("resources.settings.defaultPageSize")}>
                {t("resources.settings.defaultPageSizeHelp")}
              </HelpHint>
            }
          >
            <NumberInput
              id={`${id}-size`}
              value={meta.defaultPageSize}
              onChange={(defaultPageSize) => onChange({ defaultPageSize })}
              min={1}
              max={meta.maxPageSize}
              invalid={shown("defaultPageSize")}
            />
            {shown("defaultPageSize") && (
              <Problem>
                {t("resources.settings.defaultPageSizeRange", {
                  max: Number.isNaN(meta.maxPageSize) ? MAX_PAGE_SIZE : meta.maxPageSize,
                })}
              </Problem>
            )}
          </Row>
          <Row
            label={t("resources.settings.maxPageSize")}
            htmlFor={`${id}-max`}
            hint={
              <HelpHint label={t("resources.settings.maxPageSize")}>
                {t("resources.settings.maxPageSizeHelp")}
              </HelpHint>
            }
          >
            <NumberInput
              id={`${id}-max`}
              value={meta.maxPageSize}
              onChange={(maxPageSize) => onChange({ maxPageSize })}
              min={1}
              max={MAX_PAGE_SIZE}
              invalid={shown("maxPageSize")}
            />
            {shown("maxPageSize") && (
              <Problem>{t("resources.settings.maxPageSizeRange", { max: MAX_PAGE_SIZE })}</Problem>
            )}
          </Row>
          <Row label={t("resources.settings.delay")} htmlFor={`${id}-delay`}>
            <div className="flex flex-col gap-2.5">
              <label className="flex items-center justify-between gap-3 text-sm text-fg-muted">
                {t("resources.settings.projectDelay", { ms: projectDelay })}
                <Switch
                  checked={inherits}
                  onCheckedChange={(inherit) =>
                    onChange(
                      inherit
                        ? { delayMinMs: null, delayMaxMs: null }
                        : { delayMinMs: projectDelay, delayMaxMs: projectDelay },
                    )
                  }
                />
              </label>
              {!inherits && (
                <>
                  <span className="grid h-9 grid-cols-2 items-center rounded-lg bg-subtle p-0.5 text-xs">
                    {(["fixed", "random"] as const).map((option) => (
                      <button
                        key={option}
                        type="button"
                        aria-pressed={delayMode === option}
                        onClick={() => switchDelayMode(option)}
                        className={cn(
                          "h-full rounded-md px-2.5 transition-colors",
                          delayMode === option
                            ? "bg-surface font-medium text-fg shadow-card"
                            : "text-fg-muted hover:text-fg",
                        )}
                      >
                        {t(`editor.behavior.mode.${option}`)}
                      </button>
                    ))}
                  </span>
                  {delayMode === "fixed" ? (
                    <NumberInput
                      id={`${id}-delay`}
                      value={delayMin}
                      onChange={(value) => onChange({ delayMinMs: value, delayMaxMs: value })}
                      min={0}
                      max={MAX_DELAY_MS}
                      step={50}
                      unit="ms"
                      invalid={shown("delay")}
                    />
                  ) : (
                    <div className="grid grid-cols-2 gap-2">
                      <label className="flex flex-col gap-1 text-xs text-fg-muted">
                        {t("resources.settings.delayMin")}
                        <NumberInput
                          id={`${id}-delay`}
                          value={delayMin}
                          onChange={(delayMinMs) => onChange({ delayMinMs })}
                          min={0}
                          max={MAX_DELAY_MS}
                          step={50}
                          unit="ms"
                          invalid={shown("delay")}
                        />
                      </label>
                      <label className="flex flex-col gap-1 text-xs text-fg-muted">
                        {t("resources.settings.delayMax")}
                        <NumberInput
                          id={`${id}-delay-max`}
                          value={delayMax}
                          onChange={(delayMaxMs) => onChange({ delayMaxMs })}
                          min={0}
                          max={MAX_DELAY_MS}
                          step={50}
                          unit="ms"
                          invalid={shown("delay")}
                        />
                      </label>
                    </div>
                  )}
                </>
              )}
              {shown("delay") && <Problem>{t("resources.settings.delayRange")}</Problem>}
            </div>
          </Row>
          <Row
            label={t("resources.settings.failures")}
            htmlFor={`${id}-failures`}
            hint={
              <HelpHint label={t("resources.settings.failures")}>
                {t("resources.settings.failuresHelp")}
              </HelpHint>
            }
          >
            <div className="flex items-center gap-2">
              <div className="w-24 shrink-0">
                <NumberInput
                  id={`${id}-failures`}
                  value={meta.failureRate}
                  onChange={(failureRate) => onChange({ failureRate })}
                  min={0}
                  max={100}
                  unit="%"
                  invalid={shown("failureRate")}
                />
              </div>
              <Select
                aria-label={t("editor.behavior.failureStatus")}
                value={String(meta.failureStatusCode)}
                onValueChange={(value) => onChange({ failureStatusCode: Number(value) })}
                disabled={meta.failureRate === 0}
                options={FAILURE_CODES.map((code) => ({
                  value: String(code),
                  label: `${code} ${reasonOf(code)}`.trim(),
                }))}
                className="min-w-0 flex-1 font-mono"
              />
            </div>
            {shown("failureRate") && <Problem>{t("resources.settings.failureRange")}</Problem>}
          </Row>
          {/* Stacked, not a row: the template and its preview need the card's width. */}
          <div className="flex flex-col gap-3">
            <div className="flex items-center gap-1.5">
              <span className="text-sm font-medium text-fg">{t("resources.settings.format")}</span>
              <HelpHint label={t("resources.settings.format")}>
                {t("resources.settings.formatHelp")}
              </HelpHint>
            </div>
            <ListFormatEditor
              projectId={projectId}
              project={project?.settings}
              format={meta.listFormat}
              sample={sample}
              pageSize={meta.defaultPageSize}
              total={resource.recordCount}
              onChange={(listFormat) => onChange({ listFormat })}
            />
          </div>
        </div>
      </SettingsGroup>

      <DestinationsGroup
        id="changes"
        icon={IconSend}
        title={t("connectors.destinations.resourceTitle")}
        description={t("connectors.destinations.resourceHelp")}
        projectId={projectId}
        owner={{ kind: "resource", id: resource.id }}
        fields={fields.map((field) => field.name)}
        addHint={t("connectors.destinations.resourceAddHint")}
      />

      <SettingsGroup
        id="danger"
        icon={IconWarning}
        title={t("resources.settings.danger")}
        description={t("resources.settings.dangerDescription")}
        tone="danger"
      >
        <div className="flex flex-col divide-y divide-line">
          {[
            {
              key: "empty",
              title: t("resources.settings.empty"),
              description: t("resources.settings.emptyDescription", {
                count: resource.recordCount,
              }),
              disabled: resource.recordCount === 0,
              onClick: () => setEmptying(true),
            },
            {
              key: "delete",
              title: t("resources.detail.delete"),
              description: t("resources.detail.deleteDescription"),
              disabled: false,
              onClick: onDelete,
            },
          ].map((action) => (
            <div
              key={action.key}
              className="flex flex-col gap-3 py-4 first:pt-0 last:pb-0 sm:flex-row sm:items-center sm:justify-between"
            >
              <div className="flex flex-col gap-0.5">
                <p className="text-sm font-medium">{action.title}</p>
                <p className="text-sm text-fg-muted">{action.description}</p>
              </div>
              <Button
                variant="secondary"
                disabled={action.disabled}
                onClick={action.onClick}
                className="shrink-0 gap-2 border-danger/40 text-danger hover:bg-danger/10"
              >
                <IconDelete className="size-4" aria-hidden />
                {action.title}
              </Button>
            </div>
          ))}
        </div>
      </SettingsGroup>

      <Dialog open={emptying} onOpenChange={setEmptying}>
        <DialogContent
          title={t("resources.settings.emptyTitle")}
          description={t("resources.settings.emptyConfirm", { count: resource.recordCount })}
          footer={
            <>
              <DialogClose asChild>
                <Button variant="secondary">{t("common.cancel")}</Button>
              </DialogClose>
              <Button
                variant="danger"
                disabled={replace.isPending}
                onClick={() =>
                  replace.mutate([], {
                    onSuccess: ({ snapshotId }) => {
                      setEmptying(false);
                      undo(t("resources.settings.emptied"), undefined, snapshotId);
                    },
                  })
                }
              >
                {t("resources.settings.empty")}
              </Button>
            </>
          }
        />
      </Dialog>
    </div>
  );
}
