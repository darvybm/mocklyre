import { useEffect, useRef, useState, type ComponentType, type SVGProps } from "react";
import { useTranslation } from "react-i18next";
import { Link, useLocation } from "react-router";

import {
  IconCheck,
  IconCopy,
  IllustrationError,
  IllustrationLock,
  IllustrationOffline,
  IllustrationSearch,
} from "@/components/icons";
import { Button } from "@/components/ui/Button";
import { buttonClasses } from "@/components/ui/button-classes";
import { errorReport, loadErrorKind, type LoadErrorKind } from "@/lib/api/load-error";
import { cn } from "@/lib/cn";

/** How often an unreachable server is tried again while the message shows. */
export const OFFLINE_RETRY_MS = 5000;

const ICONS: Record<LoadErrorKind, ComponentType<SVGProps<SVGSVGElement>>> = {
  offline: IllustrationOffline,
  forbidden: IllustrationLock,
  gone: IllustrationSearch,
  server: IllustrationError,
  unexpected: IllustrationError,
};

interface LoadErrorProps {
  error: unknown;
  /** What could not be loaded, as a sentence: "No pudimos cargar los recursos." */
  what: string;
  /** Loads again; without it, no retry is offered. */
  onRetry?: () => void;
  /** Whether a retry is under way, to show it on the button. */
  retrying?: boolean;
  /** Where to go when it no longer exists; defaults to the projects. */
  back?: { to: string; label: string };
  /** A smaller version for part of a view, such as a tab or a dialog. */
  compact?: boolean;
  className?: string;
}

/**
 * What a view shows when its data did not load: why, in words the user can act on, and the way
 * out that fits: try again, go back, or copy the details to report a server failure. An
 * unreachable server is tried again on its own every few seconds while the page is visible.
 */
export function LoadError({
  error,
  what,
  onRetry,
  retrying = false,
  back,
  compact = false,
  className,
}: LoadErrorProps) {
  const { t } = useTranslation();
  const location = useLocation();
  const kind = loadErrorKind(error);
  const Icon = ICONS[kind];
  const canRetry = onRetry !== undefined && kind !== "forbidden" && kind !== "gone";

  // The latest retry, so a parent passing a new function each render does not restart the clock.
  const retry = useRef(onRetry);
  useEffect(() => {
    retry.current = onRetry;
  }, [onRetry]);
  const autoRetry = kind === "offline" && onRetry !== undefined;
  useEffect(() => {
    if (!autoRetry) {
      return undefined;
    }
    const timer = setInterval(() => {
      if (document.visibilityState === "visible") retry.current?.();
    }, OFFLINE_RETRY_MS);
    return () => clearInterval(timer);
  }, [autoRetry]);

  return (
    <div
      role="alert"
      className={cn(
        "flex flex-col items-center gap-2 px-6 text-center",
        compact ? "py-8" : "py-16",
        className,
      )}
    >
      <Icon
        className={cn(
          "mb-1",
          compact ? "size-5" : "size-6",
          kind === "server" || kind === "unexpected" ? "text-danger" : "text-fg-subtle",
        )}
        aria-hidden
      />
      <h3 className={cn("font-medium text-fg", compact ? "text-sm" : "text-[15px]")}>
        {t(`loadErrors.${kind}.title`)}
      </h3>
      <p className="max-w-sm text-sm text-pretty text-fg-muted">
        {what} {t(`loadErrors.${kind}.hint`)}
      </p>
      <div className="mt-3 flex flex-wrap justify-center gap-2">
        {canRetry && (
          <Button variant="secondary" size="sm" onClick={onRetry} disabled={retrying}>
            {retrying ? t("loadErrors.retrying") : t("common.retry")}
          </Button>
        )}
        {(kind === "server" || kind === "unexpected") && (
          <CopyDetails error={error} page={`${location.pathname}${location.search}`} />
        )}
        {kind === "forbidden" && (
          <Link to="/app/projects" className={buttonClasses("secondary", "sm")}>
            {t("loadErrors.toProjects")}
          </Link>
        )}
        {kind === "gone" && (
          <Link to={back?.to ?? "/app/projects"} className={buttonClasses("secondary", "sm")}>
            {back?.label ?? t("loadErrors.toProjects")}
          </Link>
        )}
      </div>
    </div>
  );
}

function CopyDetails({ error, page }: { error: unknown; page: string }) {
  const { t } = useTranslation();
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    if (!copied) {
      return undefined;
    }
    const timer = setTimeout(() => setCopied(false), 1500);
    return () => clearTimeout(timer);
  }, [copied]);

  const copy = async () => {
    await navigator.clipboard.writeText(errorReport(error, page, new Date()));
    setCopied(true);
  };

  return (
    <Button variant="ghost" size="sm" onClick={() => void copy()}>
      {copied ? (
        <IconCheck className="size-4 text-success" aria-hidden />
      ) : (
        <IconCopy className="size-4" aria-hidden />
      )}
      {copied ? t("common.copied") : t("loadErrors.copyDetails")}
    </Button>
  );
}
