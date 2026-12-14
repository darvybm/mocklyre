import type { ComponentType, SVGProps } from "react";
import { Link } from "react-router";

import { IconArrowRight } from "@/components/icons";

export interface ActionPill {
  key: string;
  label: string;
  /** Shown on hover: where it leads or what it creates. */
  hint?: string;
  icon: ComponentType<SVGProps<SVGSVGElement>>;
  to: string;
}

/**
 * What can be done here, said as goals: pills that flow in lines, each going straight to where it
 * is done (a dialog already open, a template already chosen, a page of the docs). No title and no
 * card around them, so they read as a way in rather than as one more section.
 */
export function ActionPills({ items, label }: { items: ActionPill[]; label: string }) {
  return (
    <ul aria-label={label} className="flex flex-wrap gap-2.5">
      {items.map(({ key, label: text, hint, icon: Glyph, to }) => (
        <li key={key}>
          <Link
            to={to}
            title={hint}
            className="group inline-flex h-10 items-center gap-2.5 rounded-full border border-line-strong bg-surface/70 pr-3 pl-3.5 text-sm font-medium text-fg backdrop-blur-sm transition-[border-color,color,box-shadow] duration-200 hover:border-brand hover:text-brand-text hover:shadow-card"
          >
            <Glyph
              className="size-[18px] text-fg-subtle transition-colors duration-200 group-hover:text-brand-text"
              aria-hidden
            />
            {text}
            <IconArrowRight
              className="size-4 text-fg-subtle transition-[color,translate] duration-200 group-hover:translate-x-0.5 group-hover:text-brand-text"
              aria-hidden
            />
          </Link>
        </li>
      ))}
    </ul>
  );
}
