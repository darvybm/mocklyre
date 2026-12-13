import type { ComponentPropsWithoutRef, ReactNode } from "react";
import { useContext, useRef, useState } from "react";
import { Link } from "react-router";

import {
  IconArrowRight,
  IconCheck,
  IconCopy,
  IconInfo,
  IconLink,
  IconWarning,
} from "@/components/icons";
import { FoldsPattern } from "@/components/brand/FoldsPattern";
import { connectorOf } from "@/features/connectors/catalog";
import { ConnectorLogo } from "@/features/connectors/ConnectorLogo";
import { cn } from "@/lib/cn";

import { DocsPageContext } from "./page-context";
import { slugify, textOf } from "./slug";

/**
 * A heading with an anchor: its id comes from its text, so links to a part of a page are stable,
 * and a link mark shows on hover to copy that link. The table of contents reads these ids.
 */
function Heading({
  tag: Tag,
  children,
  ...props
}: ComponentPropsWithoutRef<"h2"> & { tag: "h2" | "h3" }) {
  const id = slugify(textOf(children));
  return (
    <Tag
      id={id}
      {...props}
      className={cn(
        "group scroll-mt-24 font-semibold tracking-[-0.02em] text-fg",
        Tag === "h2" ? "mt-16 mb-4 text-[26px] leading-tight first:mt-0" : "mt-10 mb-3 text-xl",
      )}
    >
      <a href={`#${id}`} className="relative">
        {children}
        <IconLink
          aria-hidden
          className="absolute top-1/2 -left-6 size-4 -translate-y-1/2 text-fg-subtle opacity-0 transition-opacity group-hover:opacity-100"
        />
      </a>
    </Tag>
  );
}

export function H2(props: ComponentPropsWithoutRef<"h2">) {
  return <Heading tag="h2" {...props} />;
}

export function H3(props: ComponentPropsWithoutRef<"h3">) {
  return <Heading tag="h3" {...props} />;
}

const LANGUAGES: Record<string, string> = {
  bash: "Terminal",
  js: "JavaScript",
  ts: "TypeScript",
  json: "JSON",
  yaml: "YAML",
  kotlin: "Kotlin",
};

/**
 * A code block, highlighted at build time, under a bar with its title (a `title="..."` after the
 * language) or its language, and a button that is always there to copy it.
 */
export function Pre({ className, children, ...props }: ComponentPropsWithoutRef<"pre">) {
  const ref = useRef<HTMLPreElement>(null);
  const [copied, setCopied] = useState(false);
  const data = props as Record<string, unknown>;
  const title = typeof data["data-title"] === "string" ? data["data-title"] : undefined;
  const language = typeof data["data-language"] === "string" ? data["data-language"] : "";
  const label = title ?? LANGUAGES[language];

  const copy = () => {
    void navigator.clipboard.writeText(ref.current?.textContent ?? "").then(() => {
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    });
  };

  return (
    <figure className="my-7 overflow-hidden rounded-xl border border-line bg-subtle">
      <figcaption className="flex h-10 items-center gap-2.5 border-b border-line pr-1.5 pl-4">
        <span aria-hidden className="flex gap-1">
          <span className="size-[5px] rounded-full bg-dot-strong" />
          <span className="size-[5px] rounded-full bg-dot" />
          <span className="size-[5px] rounded-full bg-dot" />
        </span>
        <span className="min-w-0 flex-1 truncate font-mono text-[12.5px] text-fg-muted">
          {label}
        </span>
        <button
          type="button"
          onClick={copy}
          className="flex h-7 items-center gap-1.5 rounded-md px-2 text-[12.5px] text-fg-muted transition-colors hover:bg-chip hover:text-fg"
        >
          {copied ? (
            <IconCheck aria-hidden className="size-3.5 text-success" />
          ) : (
            <IconCopy aria-hidden className="size-3.5" />
          )}
          {copied ? "Copiado" : "Copiar"}
        </button>
      </figcaption>
      <pre
        ref={ref}
        {...props}
        className={cn(
          "overflow-x-auto px-5 py-4 font-mono text-[13.5px] leading-relaxed",
          className,
        )}
      >
        {children}
      </pre>
    </figure>
  );
}

/** Links inside the portal move without reloading; the rest open in a new tab. */
export function Anchor({ href = "", children, ...props }: ComponentPropsWithoutRef<"a">) {
  const className =
    "font-medium text-brand-text underline decoration-brand/40 underline-offset-[3px] transition-colors hover:decoration-brand";
  if (href.startsWith("/") && !href.startsWith("//")) {
    return (
      <Link to={href} className={className}>
        {children}
      </Link>
    );
  }
  if (href.startsWith("#")) {
    return (
      <a href={href} className={className} {...props}>
        {children}
      </a>
    );
  }
  return (
    <a href={href} target="_blank" rel="noreferrer" className={className} {...props}>
      {children}
    </a>
  );
}

const CALLOUTS = {
  nota: { icon: IconInfo, label: "Nota", tone: "text-fg-subtle" },
  consejo: { icon: IconCheck, label: "Consejo", tone: "text-success" },
  aviso: { icon: IconWarning, label: "Cuidado", tone: "text-brand" },
} as const;

/** A vertical line of dots in the current color, as wide as a dot. */
const DOTTED_LINE =
  "w-[3px] bg-[radial-gradient(circle,currentColor_1.1px,transparent_1.5px)] bg-size-[3px_7px] bg-repeat-y";

/**
 * An aside: `<Callout>` in a page, of kind "nota" (default), "consejo" or "aviso". No box: an
 * icon in the kind's color with a dotted trail down the side of the text, like the brand's bird.
 * Its title shows only when the page gives one; the kind is read out to screen readers.
 */
export function Callout({
  type = "nota",
  title,
  children,
}: {
  type?: keyof typeof CALLOUTS;
  title?: string;
  children: ReactNode;
}) {
  const { icon: Icon, label, tone } = CALLOUTS[type];
  return (
    <aside aria-label={title ?? label} className="my-8 flex gap-4 text-[15.5px] leading-relaxed">
      <span aria-hidden className={cn("flex w-[18px] shrink-0 flex-col items-center gap-2", tone)}>
        <Icon className="mt-[3px] size-[18px]" />
        <span className={cn(DOTTED_LINE, "flex-1 opacity-70")} />
      </span>
      <div className="min-w-0 text-fg-muted [&_strong]:text-fg [&>p]:my-0 [&>p+p]:mt-2">
        {title && <p className="mb-1 font-semibold text-fg">{title}</p>}
        {children}
      </div>
    </aside>
  );
}

/**
 * Numbered steps, for tutorials: `<Steps>` around a list of `### Step` headings and their text.
 * The numbers are drawn with a counter, so the headings stay plain in the source, on a dotted
 * line that joins them.
 */
export function Steps({ children }: { children: ReactNode }) {
  return (
    <div className="relative my-10 pl-12 [counter-reset:step] [&>h3]:relative [&>h3]:mt-10 [&>h3]:[counter-increment:step] [&>h3]:before:absolute [&>h3]:before:top-1/2 [&>h3]:before:-left-12 [&>h3]:before:grid [&>h3]:before:size-8 [&>h3]:before:-translate-y-1/2 [&>h3]:before:place-items-center [&>h3]:before:rounded-full [&>h3]:before:border [&>h3]:before:border-line-strong [&>h3]:before:bg-canvas [&>h3]:before:font-mono [&>h3]:before:text-[13px] [&>h3]:before:font-medium [&>h3]:before:text-fg [&>h3]:before:content-[counter(step)] [&>h3]:first:mt-0">
      <span
        aria-hidden
        className={cn(DOTTED_LINE, "absolute top-4 bottom-2 left-[14.5px] text-line-strong")}
      />
      {children}
    </div>
  );
}

/**
 * A short path to follow, for the start of a page: `<Path>` around `<PathStep>` links, numbered
 * and joined by a dotted line, side by side on wide screens.
 */
export function Path({ children }: { children: ReactNode }) {
  return (
    <ol className="relative my-10 grid gap-8 [counter-reset:path] sm:grid-cols-2">
      <span
        aria-hidden
        className="absolute top-[15px] right-0 left-4 hidden h-[3px] bg-[radial-gradient(circle,var(--color-line-strong)_1.1px,transparent_1.5px)] mask-[linear-gradient(90deg,#000_75%,transparent)] bg-size-[7px_3px] bg-repeat-x sm:block"
      />
      {children}
    </ol>
  );
}

export function PathStep({
  to,
  title,
  children,
}: {
  to: string;
  title: string;
  children: ReactNode;
}) {
  return (
    <li className="relative [counter-increment:path]">
      <Link to={to} className="group flex flex-col gap-2">
        <span
          aria-hidden
          className="grid size-8 place-items-center rounded-full border border-line-strong bg-canvas font-mono text-[13px] font-medium text-fg transition-colors group-hover:border-brand group-hover:text-brand-text before:content-[counter(path)]"
        />
        <span className="mt-2 flex items-center gap-1.5 font-semibold text-fg transition-colors group-hover:text-brand-text">
          {title}
          <IconArrowRight
            aria-hidden
            className="size-4 transition-transform group-hover:translate-x-0.5"
          />
        </span>
        <div className="text-[15px] leading-relaxed text-fg-muted [&>p]:my-0">{children}</div>
      </Link>
    </li>
  );
}

/** A row of dots that fades out to the right: the trail the brand's bird leaves, as a divider. */
export function DottedRule({ className }: { className?: string }) {
  return (
    <div
      aria-hidden
      className={cn(
        "h-[3px] bg-[radial-gradient(circle,var(--color-line-strong)_1.1px,transparent_1.5px)] mask-[linear-gradient(90deg,#000_0%,#000_55%,transparent_100%)] bg-size-[9px_3px]",
        className,
      )}
    />
  );
}

/**
 * The page's title (its "# ..." line) with the page's summary below it as a lead, over the
 * brand's paper folds fading out from the top right corner, and a dotted rule to close it.
 */
export function PageTitle({ children, ...props }: ComponentPropsWithoutRef<"h1">) {
  const { description, connector: kind } = useContext(DocsPageContext);
  const connector = kind ? connectorOf(kind) : undefined;
  return (
    <header className="relative isolate mb-12">
      <div
        aria-hidden
        className="pointer-events-none absolute -top-28 -right-24 bottom-0 -left-10 -z-10 mask-[radial-gradient(ellipse_70%_90%_at_85%_10%,#000_0%,transparent_70%)] opacity-80"
      >
        <FoldsPattern size={112} />
      </div>
      <div className="flex items-center gap-5">
        {connector && (
          <span className="grid size-14 shrink-0 place-items-center rounded-2xl border border-line bg-surface">
            <ConnectorLogo connector={connector} color="always" className="size-7" />
          </span>
        )}
        <h1
          {...props}
          className="text-[clamp(36px,4vw,52px)] leading-[1.04] font-semibold tracking-[-0.04em] text-balance text-fg"
        >
          {children}
        </h1>
      </div>
      {description && (
        <p className="mt-5 max-w-[60ch] text-[19px] leading-relaxed text-pretty text-fg-muted">
          {description}
        </p>
      )}
      <DottedRule className="mt-10" />
    </header>
  );
}
