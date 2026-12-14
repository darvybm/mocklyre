import { Dialog as DialogPrimitive } from "radix-ui";
import { useState } from "react";
import { useTranslation } from "react-i18next";

import { IconClose, IconStartTemplate } from "@/components/icons";
import { Alert } from "@/components/ui/Alert";
import { toast } from "@/components/ui/toast";
import { TemplatePicker } from "@/features/projects/TemplatePicker";
import { ApiError, NETWORK_ERROR } from "@/lib/api/api-error";

import { useAddTemplate, useTemplates, type Gallery, type TemplateSummary } from "./api";

/**
 * The templates of one section (resources, p-endpoints or webhooks) as cards, the values the
 * chosen one asks for below them, and a button that adds its pieces to the project. A piece whose
 * path or name is taken comes in as a copy, so using one twice is safe.
 */
export function TemplateGalleryDialog({
  projectId,
  gallery,
  onDone,
}: {
  projectId: string;
  gallery: Gallery;
  /** After adding it: the dialog closes and the page shows what came in. */
  onDone: () => void;
}) {
  const { t } = useTranslation();
  const templates = useTemplates(gallery, true);
  const add = useAddTemplate(projectId);
  const [picked, setPicked] = useState<TemplateSummary | undefined>();
  const [values, setValues] = useState<Record<string, string>>({});
  const template = picked ?? templates.data?.[0];

  const use = () => {
    if (!template) return;
    add.mutate(
      { id: template.id, variables: values },
      {
        onSuccess: (result) => {
          const failed = result.items.filter((item) => item.error);
          if (failed.length > 0) {
            toast.error(
              t("templates.gallery.partial", { count: failed.length }),
              failed.map((item) => item.name).join(", "),
            );
          } else {
            toast.success(t("templates.gallery.added"), template.title);
          }
          onDone();
        },
      },
    );
  };

  const error = add.error;
  const errorText =
    error instanceof ApiError
      ? error.is(NETWORK_ERROR)
        ? t("errors.network")
        : (error.detail ?? t("errors.unexpected"))
      : undefined;

  return (
    <DialogPrimitive.Portal>
      <DialogPrimitive.Overlay className="fixed inset-0 z-50 bg-overlay backdrop-blur-[2px] data-[state=open]:animate-fade-in" />
      <DialogPrimitive.Content className="fixed top-1/2 left-1/2 z-50 flex max-h-[calc(100dvh-2rem)] w-[calc(100vw-2rem)] max-w-3xl -translate-1/2 flex-col overflow-hidden rounded-2xl bg-surface shadow-overlay data-[state=open]:animate-pop-in">
        <div className="flex flex-col gap-5 overflow-y-auto p-6">
          <div className="flex items-start justify-between gap-4">
            <div className="flex flex-col gap-1.5">
              <DialogPrimitive.Title className="text-2xl font-bold tracking-[-0.03em]">
                {t(`templates.gallery.${gallery}.title`)}
              </DialogPrimitive.Title>
              <DialogPrimitive.Description className="text-sm text-fg-muted">
                {t(`templates.gallery.${gallery}.description`)}
              </DialogPrimitive.Description>
            </div>
            <DialogPrimitive.Close
              className="-mt-1 -mr-2 rounded-lg p-1.5 text-fg-subtle transition-colors hover:bg-subtle hover:text-fg"
              aria-label={t("common.close")}
            >
              <IconClose className="size-4" />
            </DialogPrimitive.Close>
          </div>

          {errorText && <Alert tone="danger">{errorText}</Alert>}

          <TemplatePicker
            templates={templates.data}
            loading={templates.isPending}
            failed={templates.isError}
            selected={template}
            onSelect={(next) => {
              setPicked(next);
              setValues({});
            }}
            values={values}
            onValuesChange={setValues}
          />
        </div>

        <div className="flex justify-end gap-2 border-t border-line px-6 py-4">
          <DialogPrimitive.Close className="h-10 rounded-xl border border-line px-4 text-sm font-medium whitespace-nowrap text-fg transition-colors hover:bg-subtle">
            {t("common.cancel")}
          </DialogPrimitive.Close>
          <button
            type="button"
            onClick={use}
            disabled={add.isPending || !template}
            className="inline-flex h-10 items-center gap-2 rounded-xl bg-brand px-4 text-sm font-semibold whitespace-nowrap text-brand-fg transition-colors hover:bg-brand-hover disabled:cursor-not-allowed disabled:opacity-60"
          >
            <IconStartTemplate className="size-4" aria-hidden />
            {add.isPending ? t("templates.gallery.adding") : t("templates.gallery.use")}
          </button>
        </div>
      </DialogPrimitive.Content>
    </DialogPrimitive.Portal>
  );
}
