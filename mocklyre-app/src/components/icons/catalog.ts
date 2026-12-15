// The icon catalog that projects and resources pick from.

import { createElement, type ComponentType, type SVGProps } from "react";

import { CatalogIcon } from "./CatalogIcon";
import { ICON_KEYS, type IconKey } from "./icon-keys";

export { ICON_CATEGORIES, ICON_KEYS, type IconCategory, type IconKey } from "./icon-keys";

type IconComponent = ComponentType<SVGProps<SVGSVGElement>>;

/** The component of each icon. */
// Made from every key, which fromEntries does not tell.
// oxlint-disable-next-line typescript/no-unsafe-type-assertion
export const ICONS = Object.fromEntries(
  ICON_KEYS.map((icon) => [
    icon,
    (props: SVGProps<SVGSVGElement>) => createElement(CatalogIcon, { icon, ...props }),
  ]),
) as Record<IconKey, IconComponent>;

export const isIconKey = (value: unknown): value is IconKey =>
  typeof value === "string" && Object.hasOwn(ICONS, value);
