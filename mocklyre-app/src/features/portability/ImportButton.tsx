import { useState } from "react";
import { useTranslation } from "react-i18next";
import { useSearchParams } from "react-router";

import {
  IconChevronDown,
  IconCode,
  IconFile,
  IconStartImport,
  IconTerminal,
  IconUpload,
} from "@/components/icons";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuTrigger,
} from "@/components/ui/DropdownMenu";
import { cn } from "@/lib/cn";

import type { ImportResponse } from "./api";
import { ImportDialog, type ImportHint } from "./ImportDialog";

/** The formats the menu offers, each with its icon; the dialog tells them apart by content. */
const SOURCES = [
  { source: "mocklyre", Icon: IconUpload },
  { source: "openapi", Icon: IconCode },
  { source: "postman", Icon: IconFile },
  { source: "curl", Icon: IconTerminal },
] as const;

/**
 * "Importar" next to a list's create button: a menu of what the user brings, then its dialog.
 * The choice only changes the example in the editor; any format goes in from any of them. A link
 * with ?import= opens it directly.
 */
export function ImportButton({
  projectId,
  onImported,
  className,
}: {
  /** Null to import a whole project as a new one. */
  projectId: string | null;
  onImported?: (response: ImportResponse) => void;
  className?: string;
}) {
  const { t } = useTranslation();
  const [opened, setOpen] = useState(false);
  const [picked, setHint] = useState<ImportHint>("mocklyre");
  // ?import=openapi (or postman, curl, mocklyre) opens it from a link, such as a page's actions.
  const [params, setParams] = useSearchParams();
  const linked = SOURCES.find(({ source }) => source === params.get("import"))?.source;
  const open = opened || linked !== undefined;
  const hint = linked ?? picked;
  const close = (next: boolean) => {
    setOpen(next);
    if (!next && linked) {
      setParams(
        (current) => {
          const updated = new URLSearchParams(current);
          updated.delete("import");
          return updated;
        },
        { replace: true },
      );
    }
  };
  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger
          className={cn(
            "inline-flex h-11 shrink-0 items-center gap-2 rounded-xl border border-line-strong px-4 text-[15px] font-medium text-fg transition-colors hover:bg-subtle data-[state=open]:bg-subtle",
            className,
          )}
        >
          <IconStartImport className="size-[18px]" aria-hidden />
          {t("portability.importMenu.label")}
          <IconChevronDown className="size-4 text-fg-subtle" aria-hidden />
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="w-64">
          <DropdownMenuLabel>{t("portability.importMenu.from")}</DropdownMenuLabel>
          {SOURCES.map(({ source, Icon }) => (
            <DropdownMenuItem
              key={source}
              icon={<Icon />}
              onSelect={() => {
                setHint(source);
                setOpen(true);
              }}
            >
              {t(`portability.importMenu.${source}`)}
            </DropdownMenuItem>
          ))}
        </DropdownMenuContent>
      </DropdownMenu>
      <ImportDialog
        projectId={projectId}
        open={open}
        onOpenChange={close}
        onImported={onImported}
        hint={hint}
      />
    </>
  );
}
