import { useState, type ReactNode } from "react";
import { Controller, useFormContext, useFormState, useWatch } from "react-hook-form";
import { useTranslation } from "react-i18next";
import { useParams } from "react-router";

import { IconEye, IconEyeClosed } from "@/components/icons";
import { CopyButton } from "@/components/ui/CopyButton";
import { Field } from "@/components/ui/Field";
import { HelpHint } from "@/components/ui/HelpHint";
import { Input } from "@/components/ui/Input";
import { NumberInput } from "@/components/ui/NumberInput";
import { Select } from "@/components/ui/Select";
import { Switch } from "@/components/ui/Switch";
import { mockBaseUrl } from "@/features/projects/api";

import { CodeViewer } from "./CodeEditor";
import { HMAC_ALGORITHMS, SIGNATURE_ENCODINGS, type EndpointFormValues } from "./endpoint-form";

const ALGORITHM_LABELS: Record<(typeof HMAC_ALGORITHMS)[number], string> = {
  SHA256: "HMAC-SHA256",
  SHA1: "HMAC-SHA1",
  SHA512: "HMAC-SHA512",
};

const HEADER = "X-Control-Key";

/** A check that turns on and off, with its fields below while it is on. */
function CheckRow({
  name,
  label,
  help,
  helpLabel,
  children,
}: {
  name: "checks.signatureOn" | "checks.failFirstOn";
  label: string;
  help: string;
  helpLabel: string;
  children: ReactNode;
}) {
  const { control } = useFormContext<EndpointFormValues>();
  const on = useWatch({ control, name });
  return (
    <div className="flex flex-col gap-3">
      <div className="flex items-center gap-2.5">
        <Controller
          control={control}
          name={name}
          render={({ field }) => (
            <Switch checked={field.value} onCheckedChange={field.onChange} aria-label={label} />
          )}
        />
        <span className="text-sm font-medium">{label}</span>
        <HelpHint label={helpLabel}>{help}</HelpHint>
      </div>
      {on && (
        <div className="grid animate-pop-in gap-4 pl-[46px] md:grid-cols-2 xl:grid-cols-4">
          {children}
        </div>
      )}
    </div>
  );
}

/**
 * What the endpoint checks before it answers, for testing how a client copes: a signature of the
 * body, as payment services sign what they send, and the first calls failing, as a flaky service
 * does. Below, how tests read what it received and start the count over.
 */
export function EndpointChecksFields({ publicId }: { publicId: string }) {
  const { t } = useTranslation();
  const { control, register } = useFormContext<EndpointFormValues>();
  const { errors } = useFormState({ control, name: "checks" });
  // The schema's messages are translation keys; only these two can come from the checks.
  const errorOf = (message: unknown) =>
    message === "errors.required"
      ? t("errors.required")
      : message === "editor.checks.badHeader"
        ? t("editor.checks.badHeader")
        : undefined;
  return (
    <div className="flex flex-col gap-5">
      <h3 className="text-sm font-semibold">{t("editor.checks.title")}</h3>
      <CheckRow
        name="checks.signatureOn"
        label={t("editor.checks.signature")}
        help={t("editor.checks.signatureHelp")}
        helpLabel={t("editor.checks.signatureHelpLabel")}
      >
        <Field label={t("editor.checks.header")} error={errorOf(errors.checks?.header?.message)}>
          {(fieldControl) => (
            <Input
              {...fieldControl}
              {...register("checks.header")}
              autoComplete="off"
              className="h-10 rounded-xl font-mono"
            />
          )}
        </Field>
        <Field label={t("editor.checks.secret")} error={errorOf(errors.checks?.secret?.message)}>
          {(fieldControl) => (
            <Input
              {...fieldControl}
              {...register("checks.secret")}
              type="password"
              autoComplete="new-password"
              className="h-10 rounded-xl font-mono"
            />
          )}
        </Field>
        <Field label={t("editor.checks.algorithm")}>
          {(fieldControl) => (
            <Controller
              control={control}
              name="checks.algorithm"
              render={({ field }) => (
                <Select
                  id={fieldControl.id}
                  value={field.value}
                  onValueChange={field.onChange}
                  options={HMAC_ALGORITHMS.map((value) => ({
                    value,
                    label: ALGORITHM_LABELS[value],
                  }))}
                />
              )}
            />
          )}
        </Field>
        <div className="grid grid-cols-2 gap-3">
          <Field label={t("editor.checks.encoding")}>
            {(fieldControl) => (
              <Controller
                control={control}
                name="checks.encoding"
                render={({ field }) => (
                  <Select
                    id={fieldControl.id}
                    value={field.value}
                    onValueChange={field.onChange}
                    options={SIGNATURE_ENCODINGS.map((value) => ({
                      value,
                      label: t(`editor.checks.encodings.${value}`),
                    }))}
                  />
                )}
              />
            )}
          </Field>
          <Field label={t("editor.checks.prefix")}>
            {(fieldControl) => (
              <Input
                {...fieldControl}
                {...register("checks.prefix")}
                placeholder="sha256="
                autoComplete="off"
                className="h-10 rounded-xl font-mono"
              />
            )}
          </Field>
        </div>
      </CheckRow>

      <CheckRow
        name="checks.failFirstOn"
        label={t("editor.checks.failFirst")}
        help={t("editor.checks.failFirstHelp")}
        helpLabel={t("editor.checks.failFirstHelpLabel")}
      >
        <Field label={t("editor.checks.times")}>
          {(fieldControl) => (
            <Controller
              control={control}
              name="checks.times"
              render={({ field }) => (
                <NumberInput
                  id={fieldControl.id}
                  value={field.value}
                  onChange={field.onChange}
                  min={1}
                  max={1000}
                  invalid={false}
                />
              )}
            />
          )}
        </Field>
        <Field label={t("editor.checks.status")}>
          {(fieldControl) => (
            <Controller
              control={control}
              name="checks.status"
              render={({ field }) => (
                <NumberInput
                  id={fieldControl.id}
                  value={field.value}
                  onChange={field.onChange}
                  min={400}
                  max={599}
                  invalid={false}
                />
              )}
            />
          )}
        </Field>
      </CheckRow>

      <FromTests publicId={publicId} />
    </div>
  );
}

/** How tests read what the endpoint received and start its checks over; once it is saved. */
function FromTests({ publicId }: { publicId: string }) {
  const { t } = useTranslation();
  const { control } = useFormContext<EndpointFormValues>();
  const key = useWatch({ control, name: "controlKey" });
  const { endpointId } = useParams();
  const [shown, setShown] = useState(false);
  if (!key || !endpointId || !publicId) return null;
  const url = `${mockBaseUrl(publicId)}/_endpoints/${endpointId}`;
  const snippet = [
    `curl ${url}/requests \\`,
    `  -H "${HEADER}: ${key}"`,
    "",
    `curl -X POST ${url}/reset \\`,
    `  -H "${HEADER}: ${key}"`,
  ].join("\n");

  return (
    <div className="flex flex-col gap-3 border-t border-line pt-4">
      <span className="flex items-center gap-1.5">
        <h3 className="text-sm font-semibold">{t("editor.checks.fromTests")}</h3>
        <HelpHint label={t("editor.checks.fromTestsHelpLabel")}>
          {t("editor.checks.fromTestsHelp")}
        </HelpHint>
      </span>
      <div className="flex flex-wrap items-center gap-3">
        <span className="text-sm text-fg-muted">{t("streams.controlApi.key")}</span>
        <code className="min-w-0 flex-1 truncate font-mono text-[13px]">
          {shown ? key : `${key.slice(0, 3)}${"•".repeat(16)}${key.slice(-4)}`}
        </code>
        <button
          type="button"
          onClick={() => setShown(!shown)}
          aria-label={shown ? t("streams.controlApi.hide") : t("streams.controlApi.show")}
          title={shown ? t("streams.controlApi.hide") : t("streams.controlApi.show")}
          className="grid size-8 place-items-center rounded-lg text-fg-subtle transition-colors hover:bg-subtle hover:text-fg"
        >
          {shown ? (
            <IconEyeClosed className="size-4" aria-hidden />
          ) : (
            <IconEye className="size-4" aria-hidden />
          )}
        </button>
        <CopyButton value={key} label={t("streams.controlApi.copyKey")} />
      </div>
      <ul className="flex flex-col divide-y divide-line border-t border-line">
        {(["requests", "reset"] as const).map((action) => (
          <li
            key={action}
            className="grid gap-x-4 gap-y-1 py-2.5 sm:grid-cols-[minmax(0,14rem)_minmax(0,1fr)] sm:items-baseline"
          >
            <code className="truncate font-mono text-[13px]">
              <span className="font-semibold text-brand-text">
                {action === "requests" ? "GET" : "POST"}
              </span>{" "}
              <span className="text-fg-subtle">…</span>/{action}
            </code>
            <span className="text-sm text-fg-muted">{t(`editor.checks.control.${action}`)}</span>
          </li>
        ))}
      </ul>
      <CodeViewer value={snippet} language="text" label={t("editor.checks.example")} />
    </div>
  );
}
