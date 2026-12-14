import { useTranslation } from "react-i18next";
import { useSearchParams } from "react-router";

import { IconStartTemplate } from "@/components/icons";

/**
 * In a "new" dialog: swaps it for the section's template gallery, both living in the URL, so the
 * way back is the browser's.
 */
export function UseTemplateLink() {
  const { t } = useTranslation();
  const [, setParams] = useSearchParams();
  return (
    <button
      type="button"
      onClick={() =>
        setParams((current) => {
          const next = new URLSearchParams(current);
          for (const key of ["new", "start", "use", "template", "preset"]) next.delete(key);
          next.set("templates", "1");
          return next;
        })
      }
      className="-ml-2 inline-flex h-8 items-center gap-1.5 self-start rounded-lg px-2 text-sm font-medium text-fg-muted transition-colors hover:bg-subtle hover:text-fg"
    >
      <IconStartTemplate className="size-4" aria-hidden />
      {t("templates.gallery.link")}
    </button>
  );
}
