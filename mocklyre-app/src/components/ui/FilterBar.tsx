import type { ReactNode } from "react";

/**
 * The toolbar of every list: its filter tabs on the left, sitting on a thin rule, and the search,
 * menus and order on the right. When both do not fit in one row, whatever the width of the window,
 * the tools go above in a full row of their own and the tabs stay on the rule. A search box that
 * can grow ("flex-auto") takes the room left in that row.
 */
export function FilterBar({ filters, children }: { filters?: ReactNode; children?: ReactNode }) {
  return (
    // Lines stack upwards here, so "items-start" is what sits both sides on the rule.
    <div className="flex flex-wrap-reverse items-start gap-x-6 gap-y-2 border-b border-line">
      {/* Takes nearly all the spare room of a shared row, so the tools only grow alone in theirs. */}
      <div className="min-w-0 grow-[9999]">{filters}</div>
      {children && (
        <div className="flex min-w-0 grow flex-wrap items-center gap-1 pb-2 max-md:[&>*:first-child]:basis-full">
          {children}
        </div>
      )}
    </div>
  );
}
