import type { ReactNode } from "react";
import { useEffect } from "react";
import { Link } from "react-router";

import { Bird } from "@/components/brand/Bird";
import { FoldsPattern } from "@/components/brand/FoldsPattern";
import { IconArrowRight, IconSearch } from "@/components/icons";
import { AVAILABLE_CONNECTORS } from "@/features/connectors/catalog";
import { ConnectorLogo } from "@/features/connectors/ConnectorLogo";

import { iconOf } from "./page-icons";
import { connectorSlug, SECTIONS } from "./pages";
import { openDocsSearch } from "./search-events";

const pagesOf = (slug: (typeof SECTIONS)[number]["slug"]) =>
  SECTIONS.find((section) => section.slug === slug)?.pages ?? [];

/** A dotted path in the line color, the trail the brand's illustrations leave. */
function Trail({ d }: { d: string }) {
  return (
    <path
      d={d}
      fill="none"
      stroke="var(--color-line-strong)"
      strokeWidth={3}
      strokeLinecap="round"
      strokeDasharray="0.1 9"
    />
  );
}

/** A paper plane taking off: getting started. */
function PlaneDrawing() {
  return (
    <svg viewBox="0 0 160 96" aria-hidden className="h-full w-auto overflow-visible">
      <Trail d="M8 88C36 84 50 62 74 60C88 59 92 54 98 50" />
      <g
        fill="var(--color-surface)"
        stroke="currentColor"
        strokeWidth={1.6}
        strokeLinejoin="round"
        className="transition-transform duration-300 group-hover:translate-x-1 group-hover:-translate-y-1"
      >
        <path d="M150 14L96 38L116 46Z" />
        <path d="M150 14L116 46L122 66Z" />
        <path d="M116 46L112 58L122 66" />
        <circle cx="150" cy="14" r="3" fill="var(--color-brand)" stroke="none" />
      </g>
    </svg>
  );
}

/** A folded paper box: the parts of the product. */
function BoxDrawing() {
  return (
    <svg viewBox="0 0 160 96" aria-hidden className="h-full w-auto overflow-visible">
      <Trail d="M8 88C30 86 40 74 52 70" />
      <g
        className="transition-transform duration-300 group-hover:-translate-y-1"
        strokeLinejoin="round"
      >
        <path
          d="M100 8L140 28V70L100 90L60 70V28Z"
          fill="var(--color-surface)"
          stroke="currentColor"
          strokeWidth={1.6}
        />
        <path
          d="M60 28L140 70M60 70L100 48"
          fill="none"
          stroke="var(--color-line-strong)"
          strokeWidth={1.2}
          strokeDasharray="3 4"
        />
        <path
          d="M60 28L100 48L140 28M100 48V90"
          fill="none"
          stroke="currentColor"
          strokeWidth={1.6}
        />
        <circle cx="100" cy="8" r="3" fill="var(--color-brand)" />
      </g>
    </svg>
  );
}

/** A folded paper map with a route marked on it: real projects, from start to end. */
function MapDrawing() {
  return (
    <svg viewBox="0 0 160 96" aria-hidden className="h-full w-auto overflow-visible">
      <g
        className="transition-transform duration-300 group-hover:-translate-y-1"
        strokeLinejoin="round"
      >
        <path
          d="M24 22L58 10L92 22L126 10V74L92 86L58 74L24 86Z"
          fill="var(--color-surface)"
          stroke="currentColor"
          strokeWidth={1.6}
        />
        <path d="M58 10V74M92 22V86" fill="none" stroke="currentColor" strokeWidth={1.6} />
        <path
          d="M36 70C46 56 52 60 64 48C74 38 84 52 96 42C104 36 108 30 112 26"
          fill="none"
          stroke="var(--color-line-strong)"
          strokeWidth={2.6}
          strokeLinecap="round"
          strokeDasharray="0.1 7"
        />
        <circle cx="36" cy="70" r="2.5" fill="currentColor" />
        <path
          d="M112 26c0-5 4-8 8-8s8 3 8 8c0 6-8 13-8 13s-8-7-8-13Z"
          fill="var(--color-surface)"
          stroke="var(--color-brand)"
          strokeWidth={1.6}
          transform="translate(-8 -14)"
        />
        <circle cx="112" cy="12" r="2.2" fill="var(--color-brand)" />
      </g>
    </svg>
  );
}

/** One of the three ways in: a drawing over faint folds, the section and how much it holds. */
function Door({
  to,
  drawing,
  title,
  count,
  children,
}: {
  to: string;
  drawing: ReactNode;
  title: string;
  count: string;
  children: ReactNode;
}) {
  return (
    <Link
      to={to}
      className="group relative isolate flex flex-col overflow-hidden rounded-2xl border border-line bg-surface transition-colors duration-200 hover:border-line-strong"
    >
      <div className="relative flex h-40 items-end border-b border-line px-6 pb-5 text-fg-subtle">
        <div
          aria-hidden
          className="absolute inset-0 -z-10 mask-[radial-gradient(ellipse_80%_100%_at_70%_0%,#000,transparent_75%)] opacity-70"
        >
          <FoldsPattern size={96} />
        </div>
        <div className="h-24">{drawing}</div>
      </div>
      <div className="flex flex-1 flex-col gap-2 p-6">
        <h2 className="text-xl font-semibold tracking-[-0.02em] text-fg">{title}</h2>
        <p className="text-[15px] leading-relaxed text-pretty text-fg-muted">{children}</p>
        <span className="mt-auto flex items-center justify-between pt-4 text-[13.5px] text-fg-subtle">
          {count}
          <IconArrowRight
            aria-hidden
            className="size-4 text-fg-muted transition-[transform,color] duration-200 group-hover:translate-x-1 group-hover:text-brand"
          />
        </span>
      </div>
    </Link>
  );
}

/** Pages people come back to, beyond the first read, with the icon of the page they live in. */
const SHORTCUTS = [
  {
    to: "/docs/funciones/recursos#plantilla-del-objeto",
    title: "Plantilla del objeto",
    page: ["funciones", "recursos"],
  },
  { to: "/docs/referencia/generadores", title: "Generadores", page: ["referencia", "generadores"] },
  {
    to: "/docs/funciones/streams#caos",
    title: "Caos en un stream",
    page: ["funciones", "streams"],
  },
  { to: "/docs/funciones/escenarios", title: "Escenarios", page: ["funciones", "escenarios"] },
  { to: "/docs/referencia/cabeceras", title: "Cabeceras", page: ["referencia", "cabeceras"] },
  { to: "/docs/referencia/api", title: "API de administración", page: ["referencia", "api"] },
  {
    to: "/docs/referencia/servidor",
    title: "Configuración del servidor",
    page: ["referencia", "servidor"],
  },
  {
    to: "/docs/funciones/importar-exportar",
    title: "Importar y exportar",
    page: ["funciones", "importar-exportar"],
  },
] as const;

const rowLink =
  "group -mx-2.5 flex items-center gap-3 rounded-lg px-2.5 py-2 text-[14.5px] text-fg-muted transition-colors hover:bg-subtle hover:text-fg";

/**
 * The portal's front page at /docs: a title with a large search, three ways in (getting started,
 * the product's parts, use cases), every connector by its logo, and shortcuts to the reference.
 */
export function DocsHome() {
  useEffect(() => {
    document.title = "Documentación de Mocklyre";
  }, []);

  return (
    <main className="mx-auto max-w-[1080px] py-12 lg:py-16">
      <header className="relative isolate">
        <div
          aria-hidden
          className="pointer-events-none absolute -top-32 -right-24 -bottom-10 -left-10 -z-10 mask-[radial-gradient(ellipse_70%_90%_at_75%_15%,#000_0%,transparent_72%)] opacity-80"
        >
          <FoldsPattern size={112} />
        </div>
        <svg
          viewBox="0 0 520 380"
          aria-hidden
          className="pointer-events-none absolute top-[-56px] right-0 -z-10 hidden w-[min(48vw,660px)] overflow-visible text-fg-subtle opacity-[0.16] lg:block"
        >
          <path
            d="M10 370C90 350 120 260 210 275C290 288 300 220 330 190"
            fill="none"
            stroke="var(--color-line-strong)"
            strokeWidth={6}
            strokeLinecap="round"
            strokeDasharray="0.1 20"
          />
          <Bird x={220} y={-10} width={300} rotate={-8} eye="currentColor" />
        </svg>
        <h1 className="text-[clamp(40px,5vw,60px)] leading-[1.02] font-semibold tracking-[-0.045em] text-balance text-fg">
          Documentación
        </h1>
        <p className="mt-5 max-w-[600px] text-[19px] leading-relaxed text-pretty text-fg-muted">
          Todo lo que hace Mocklyre, explicado con ejemplos que puedes copiar y probar: desde
          instalarlo hasta simular un sistema completo.
        </p>
        <button
          type="button"
          onClick={openDocsSearch}
          className="mt-9 flex h-14 w-full max-w-[600px] items-center gap-3 rounded-2xl border border-line-strong bg-surface pr-3 pl-5 text-left text-[16px] text-fg-subtle transition-colors hover:border-fg-subtle"
        >
          <IconSearch aria-hidden className="size-5 shrink-0" />
          <span className="flex-1 truncate">Busca una función, un conector o una cabecera</span>
          <kbd className="hidden rounded-md border border-line bg-subtle px-2 py-0.5 font-mono text-[12px] text-fg-muted sm:block">
            Ctrl K
          </kbd>
        </button>
      </header>

      <div className="mt-16 grid gap-4 md:grid-cols-3">
        <Door
          to="/docs/empezar/introduccion"
          drawing={<PlaneDrawing />}
          title="Empezar"
          count={`${pagesOf("empezar").length} guías, cinco minutos`}
        >
          Qué es Mocklyre, cómo instalarlo con un comando y tu primera API con datos realistas.
        </Door>
        <Door
          to="/docs/funciones/recursos"
          drawing={<BoxDrawing />}
          title="Funciones"
          count={`${pagesOf("funciones").length} funciones, cada opción explicada`}
        >
          Recursos, endpoints, streams, webhooks, escenarios y el resto de la consola.
        </Door>
        <Door
          to="/docs/casos-de-uso/microservicios"
          drawing={<MapDrawing />}
          title="Casos de uso"
          count={`${pagesOf("casos-de-uso").length} tutoriales completos`}
        >
          Proyectos reales de principio a fin: microservicios, pagos, una app móvil, un dashboard.
        </Door>
      </div>

      <section aria-labelledby="conectores" className="mt-20">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <h2 id="conectores" className="text-2xl font-semibold tracking-[-0.02em] text-fg">
              {AVAILABLE_CONNECTORS.length} conectores
            </h2>
            <p className="mt-2 max-w-[560px] text-[15px] leading-relaxed text-fg-muted">
              Lleva los eventos de tus streams, recursos y webhooks a colas, bases de datos y
              herramientas. Cada uno con su guía y cómo probarlo en local.
            </p>
          </div>
          <Link
            to="/docs/funciones/conectores"
            className="flex items-center gap-1.5 text-[14.5px] font-medium text-brand-text hover:underline"
          >
            Cómo funcionan
            <IconArrowRight aria-hidden className="size-4" />
          </Link>
        </div>
        <ul className="mt-8 grid grid-cols-2 gap-x-4 gap-y-1 sm:grid-cols-3 lg:grid-cols-4">
          {AVAILABLE_CONNECTORS.map((connector) => (
            <li key={connector.kind}>
              <Link
                to={`/docs/funciones/conectores/${connectorSlug(connector.kind)}`}
                className={rowLink}
              >
                <ConnectorLogo connector={connector} color="hover" className="size-[18px]" />
                <span className="truncate">{connector.name}</span>
              </Link>
            </li>
          ))}
        </ul>
      </section>

      <section aria-labelledby="atajos" className="mt-20">
        <h2 id="atajos" className="text-2xl font-semibold tracking-[-0.02em] text-fg">
          Atajos
        </h2>
        <ul className="mt-6 grid gap-x-4 gap-y-1 sm:grid-cols-2 lg:grid-cols-4">
          {SHORTCUTS.map((shortcut) => {
            const Icon = iconOf(shortcut.page[0], shortcut.page[1]);
            return (
              <li key={shortcut.to}>
                <Link to={shortcut.to} className={rowLink}>
                  <Icon
                    aria-hidden
                    className="size-[18px] shrink-0 text-fg-subtle transition-colors group-hover:text-brand"
                  />
                  {shortcut.title}
                </Link>
              </li>
            );
          })}
        </ul>
      </section>
    </main>
  );
}
