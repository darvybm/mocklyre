import type { TFunction } from "i18next";

import { ApiError } from "./api-error";

/** What to say when a path already belongs to something of another kind; else undefined. */
export function pathInUseText(error: unknown, t: TFunction): string | undefined {
  if (!(error instanceof ApiError) || !error.pathOwner) return undefined;
  const { kind, route } = error.pathOwner;
  return t(`errors.pathInUse.${kind}`, { route });
}
