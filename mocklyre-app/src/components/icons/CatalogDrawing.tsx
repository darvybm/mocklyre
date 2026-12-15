import type { SVGProps } from "react";

import { DRAWINGS } from "./drawings";
import type { IconKey } from "./icon-keys";

/** An icon of the catalog, along with the whole catalog: use CatalogIcon, which loads it. */
export default function CatalogDrawing({
  icon,
  ...props
}: SVGProps<SVGSVGElement> & { icon: IconKey }) {
  const Icon = DRAWINGS[icon];
  return <Icon {...props} />;
}
