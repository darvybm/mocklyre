import { useTranslation } from "react-i18next";

import {
  IconCard,
  IconCart,
  IconCheck,
  IconClock,
  IconCpu,
  IconFile,
  IconLock,
  IconPulse,
  IconSend,
  IconStartTemplate,
  IconUser,
  IconWebhook,
} from "@/components/icons";
import { Alert } from "@/components/ui/Alert";
import { Field } from "@/components/ui/Field";
import { Input } from "@/components/ui/Input";
import { Select } from "@/components/ui/Select";
import { Skeleton } from "@/components/ui/Skeleton";
import { cn } from "@/lib/cn";

import type { TemplateSummary } from "./api";

const TEMPLATE_ICONS = {
  cart: IconCart,
  lock: IconLock,
  card: IconCard,
  cpu: IconCpu,
  user: IconUser,
  task: IconCheck,
  post: IconFile,
  mail: IconSend,
  heart: IconPulse,
  clock: IconClock,
  bell: IconWebhook,
} as const;

function iconOf(template: TemplateSummary) {
  const icon = Object.entries(TEMPLATE_ICONS).find(([key]) => key === template.icon);
  return icon ? icon[1] : IconStartTemplate;
}

/** What a template creates, such as "1 recurso" and "5 p-endpoints", each on its own. */
function Pieces({ template }: { template: TemplateSummary }) {
  const { t } = useTranslation();
  const counts = [
    ["resources", template.resources],
    ["endpoints", template.endpoints],
    ["streams", template.streams],
    ["webhooks", template.webhooks],
    ["scenarios", template.scenarios],
  ] as const;
  return (
    <span className="flex flex-wrap gap-x-3 gap-y-0.5 font-mono text-[11px] text-fg-subtle">
      {counts
        .filter(([, count]) => count > 0)
        .map(([key, count]) => (
          <span key={key}>{t(`projects.templates.pieces.${key}`, { count })}</span>
        ))}
    </span>
  );
}

/**
 * Templates as cards (for a new project or a section's gallery), and below the chosen one the
 * values it asks for (a store's name, a currency), each with its default already in place.
 */
export function TemplatePicker({
  templates,
  loading,
  failed,
  selected,
  onSelect,
  values,
  onValuesChange,
}: {
  templates: TemplateSummary[] | undefined;
  loading: boolean;
  failed: boolean;
  selected: TemplateSummary | undefined;
  onSelect: (template: TemplateSummary) => void;
  values: Record<string, string>;
  onValuesChange: (values: Record<string, string>) => void;
}) {
  const { t } = useTranslation();

  if (failed) {
    return <Alert tone="danger">{t("projects.templates.loadError")}</Alert>;
  }
  if (loading || !templates) {
    return (
      <div className="grid gap-2 sm:grid-cols-2">
        <Skeleton className="h-24 rounded-xl" />
        <Skeleton className="h-24 rounded-xl" />
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-4">
      <fieldset className="flex flex-col gap-2">
        <legend className="sr-only">{t("projects.templates.choose")}</legend>
        <div className="grid gap-2 sm:grid-cols-2">
          {templates.map((template) => {
            const Icon = iconOf(template);
            const checked = template.id === selected?.id;
            return (
              <label
                key={template.id}
                className={cn(
                  "flex cursor-pointer items-start gap-3 rounded-xl border px-3.5 py-3 transition-colors",
                  "has-focus-visible:border-brand has-focus-visible:ring-1 has-focus-visible:ring-brand",
                  checked
                    ? "border-brand bg-brand-soft/40"
                    : "border-line hover:border-line-strong",
                )}
              >
                <input
                  type="radio"
                  name="project-template"
                  value={template.id}
                  checked={checked}
                  onChange={() => onSelect(template)}
                  className="sr-only"
                />
                <Icon
                  className={cn(
                    "mt-0.5 size-[18px] shrink-0",
                    checked ? "text-brand-text" : "text-fg-subtle",
                  )}
                  aria-hidden
                />
                <span className="flex min-w-0 flex-col gap-1">
                  <span className="text-sm font-medium text-fg">{template.title}</span>
                  <span className="line-clamp-2 text-xs text-fg-muted">{template.description}</span>
                  <Pieces template={template} />
                </span>
              </label>
            );
          })}
        </div>
      </fieldset>

      {selected && selected.variables.length > 0 && (
        <div className="grid gap-4 sm:grid-cols-2">
          {selected.variables.map((variable) => {
            const value = values[variable.key] ?? variable.defaultValue;
            const change = (next: string) => onValuesChange({ ...values, [variable.key]: next });
            return (
              <Field key={variable.key} label={variable.label}>
                {(control) =>
                  variable.options ? (
                    <Select
                      {...control}
                      value={value}
                      onValueChange={change}
                      options={variable.options.map((option) => ({
                        value: option,
                        label: option,
                      }))}
                    />
                  ) : (
                    <Input
                      {...control}
                      value={value}
                      maxLength={100}
                      autoComplete="off"
                      onChange={(event) => change(event.target.value)}
                      className="h-11 rounded-xl"
                    />
                  )
                }
              </Field>
            );
          })}
        </div>
      )}
    </div>
  );
}
