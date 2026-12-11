import { useTranslation } from "react-i18next";
import { isRouteErrorResponse, useRouteError } from "react-router";

import { LoadError } from "@/components/ui/LoadError";
import { ApiError } from "@/lib/api/api-error";

/**
 * What a screen shows when it cannot be shown: its code did not download (the server restarted or
 * the connection dropped) or it failed while rendering. Inside the console it takes the place of
 * the screen only, so the navigation stays usable. Trying again reloads the page, which also picks
 * up a newer version of the app.
 */
export function RouteError() {
  const { t } = useTranslation();
  const error = useRouteError();
  const cause = isRouteErrorResponse(error)
    ? new ApiError(error.status, { title: error.statusText })
    : error;

  return (
    <div className="flex min-h-[60vh] items-center justify-center">
      <LoadError
        error={cause}
        what={t("loadErrors.page")}
        onRetry={() => globalThis.location.reload()}
      />
    </div>
  );
}
