import type { ComponentPropsWithoutRef } from "react";

import { cn } from "@/lib/cn";

import { Anchor, Callout, H2, H3, PageTitle, Path, PathStep, Pre, Steps } from "./mdx-components";

/** How Markdown elements render in the portal: the article's typography. */
export const mdxComponents = {
  h1: PageTitle,
  h2: H2,
  h3: H3,
  p: (props: ComponentPropsWithoutRef<"p">) => (
    <p className="my-4 text-[16px] leading-[1.75] text-fg-muted" {...props} />
  ),
  a: Anchor,
  ul: (props: ComponentPropsWithoutRef<"ul">) => (
    <ul
      className="my-4 flex list-disc flex-col gap-2 pl-6 text-[16px] leading-[1.7] text-fg-muted marker:text-fg-subtle"
      {...props}
    />
  ),
  ol: (props: ComponentPropsWithoutRef<"ol">) => (
    <ol
      className="my-4 flex list-decimal flex-col gap-2 pl-6 text-[16px] leading-[1.7] text-fg-muted marker:text-fg-subtle"
      {...props}
    />
  ),
  strong: (props: ComponentPropsWithoutRef<"strong">) => (
    <strong className="font-semibold text-fg" {...props} />
  ),
  // Inline code only: code inside a block keeps the highlighter's markup.
  code: ({ className, ...props }: ComponentPropsWithoutRef<"code">) => (
    <code
      className={cn(
        "[:not(pre)>&]:rounded-md [:not(pre)>&]:bg-subtle [:not(pre)>&]:px-1.5 [:not(pre)>&]:py-0.5 [:not(pre)>&]:font-mono [:not(pre)>&]:text-[0.875em] [:not(pre)>&]:text-fg [td_&]:whitespace-nowrap",
        className,
      )}
      {...props}
    />
  ),
  pre: Pre,
  blockquote: (props: ComponentPropsWithoutRef<"blockquote">) => (
    <blockquote className="my-6 border-l-2 border-brand pl-4 text-fg-muted italic" {...props} />
  ),
  table: (props: ComponentPropsWithoutRef<"table">) => (
    <div className="my-6 overflow-x-auto rounded-xl border border-line">
      <table className="w-full border-collapse text-left text-[14.5px]" {...props} />
    </div>
  ),
  th: (props: ComponentPropsWithoutRef<"th">) => (
    <th
      className="border-b border-line bg-subtle/60 px-4 py-2.5 font-semibold text-fg"
      {...props}
    />
  ),
  td: (props: ComponentPropsWithoutRef<"td">) => (
    <td
      className="border-b border-line px-4 py-2.5 align-top text-fg-muted [tr:last-child>&]:border-0"
      {...props}
    />
  ),
  hr: () => <hr className="my-10 border-line" />,
  Callout,
  Path,
  PathStep,
  Steps,
};
