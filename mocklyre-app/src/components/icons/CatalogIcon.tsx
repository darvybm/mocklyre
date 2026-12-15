import { lazy, Suspense, type ComponentType, type SVGProps } from "react";

import IconDatabase from "~icons/solar/database-linear";
import IconFolder from "~icons/solar/folder-linear";

import type { IconKey } from "./icon-keys";

type IconProps = SVGProps<SVGSVGElement>;

/** The icons of projects and resources that picked none: most of them, so they come at once. */
const DEFAULTS: Partial<Record<IconKey, ComponentType<IconProps>>> = {
  folder: IconFolder,
  database: IconDatabase,
};

interface Drawing {
  default: ComponentType<IconProps & { icon: IconKey }>;
}

// A drawing that cannot be loaded leaves its place empty instead of taking the page down.
const CatalogDrawing = lazy((): Promise<Drawing> =>
  import("./CatalogDrawing").catch(() => ({ default: () => null })),
);

/** An icon of the catalog. The drawings load the first time one is shown, its space kept free. */
export function CatalogIcon({ icon, ...props }: IconProps & { icon: IconKey }) {
  const Default = DEFAULTS[icon];
  if (Default) return <Default {...props} />;
  return (
    <Suspense fallback={<svg width="1.2em" height="1.2em" {...props} />}>
      <CatalogDrawing icon={icon} {...props} />
    </Suspense>
  );
}
