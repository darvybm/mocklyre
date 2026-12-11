import { useTranslation } from "react-i18next";
import { Navigate, Outlet, useLocation } from "react-router";

import { LoadError } from "@/components/ui/LoadError";
import { FullPageLoader } from "@/components/ui/Loader";

import { useSession } from "./api";
import { loginPathFor } from "./redirect";

/** Renders the nested routes only when there is a session; otherwise sends the user to sign in. */
export function RequireAuth() {
  const { t } = useTranslation();
  const location = useLocation();
  const session = useSession();

  if (session.isPending) {
    return <FullPageLoader label={t("common.loading")} />;
  }

  if (session.isError) {
    return (
      <div className="flex min-h-dvh items-center justify-center">
        <LoadError
          error={session.error}
          what={t("errors.sessionCheck")}
          onRetry={() => void session.refetch()}
          retrying={session.isFetching}
        />
      </div>
    );
  }

  if (session.data === null) {
    const here = `${location.pathname}${location.search}${location.hash}`;
    return <Navigate to={loginPathFor(here)} replace />;
  }

  return <Outlet />;
}
