import type { ComponentType } from "react";

import type { ConnectorCategory } from "@/features/connectors/catalog";
import { AVAILABLE_CATEGORIES, AVAILABLE_CONNECTORS } from "@/features/connectors/catalog";

/** How the menu groups the connectors, in the catalog's order. */
const CONNECTOR_GROUPS: Record<ConnectorCategory, string> = {
  queues: "Colas y mensajería",
  analytics: "Analítica y datos",
  observability: "Observabilidad",
  realtime: "Tiempo real",
  databases: "Bases de datos",
  messaging: "Chat y avisos",
  generic: "HTTP y automatización",
};

/** A connector's page slug: its kind, lower-cased, as /docs/funciones/conectores/<slug>. */
export const connectorSlug = (kind: string) => kind.toLowerCase().replaceAll("_", "-");

/**
 * One page per service the app offers, so a service that becomes available fails the page test
 * until it has its page too.
 */
const CONNECTOR_PAGES: readonly DocsSubpage[] = AVAILABLE_CATEGORIES.flatMap((category) =>
  AVAILABLE_CONNECTORS.filter((connector) => connector.category === category).map((connector) => ({
    slug: connectorSlug(connector.kind),
    title: connector.name,
    group: CONNECTOR_GROUPS[category],
    connector: connector.kind,
  })),
);

/**
 * The documentation portal's table of contents: its sections and their pages, in reading order.
 * Each page is a file at src/docs/<section>/<page>.mdx; this list gives the order and the titles
 * the menu shows, and the slugs are the URL (/docs/<section>/<page>).
 *
 * To add a page: write its .mdx file and add it here. A page listed without a file fails the
 * check in pages.test.ts, so the menu never links to nothing.
 */
export const SECTIONS = [
  {
    slug: "empezar",
    title: "Empezar",
    pages: [
      { slug: "introduccion", title: "Introducción" },
      { slug: "instalacion", title: "Instalación" },
      { slug: "primer-proyecto", title: "Tu primer proyecto" },
    ],
  },
  {
    slug: "funciones",
    title: "Funciones",
    pages: [
      { slug: "recursos", title: "Recursos" },
      { slug: "endpoints", title: "p-endpoints" },
      { slug: "plantillas", title: "Plantillas de respuesta" },
      { slug: "escenarios", title: "Escenarios" },
      { slug: "streams", title: "Streams" },
      { slug: "webhooks", title: "Webhooks" },
      { slug: "conectores", title: "Conectores", children: CONNECTOR_PAGES },
      { slug: "snapshots", title: "Snapshots" },
      { slug: "inspector", title: "Inspector" },
      { slug: "consola", title: "Consola" },
      { slug: "documentacion", title: "Documentación de tu API" },
      { slug: "importar-exportar", title: "Importar y exportar" },
      { slug: "autenticacion", title: "Autenticación" },
      { slug: "configuracion", title: "Configuración del proyecto" },
      { slug: "cuenta", title: "Tu cuenta" },
      { slug: "administracion", title: "Administración de usuarios" },
    ],
  },
  {
    slug: "casos-de-uso",
    title: "Casos de uso",
    pages: [
      { slug: "microservicios", title: "Microservicios" },
      { slug: "app-movil", title: "App móvil" },
      { slug: "pagos", title: "Pagos" },
      { slug: "bolsa-de-valores", title: "Bolsa de valores" },
      { slug: "sdk", title: "Librerías y SDK" },
      { slug: "dashboard", title: "Dashboard en tiempo real" },
      { slug: "pruebas-e2e", title: "Pruebas E2E en el CI" },
      { slug: "demo", title: "Demo para un cliente" },
    ],
  },
  {
    slug: "referencia",
    title: "Referencia",
    pages: [
      { slug: "generadores", title: "Generadores" },
      { slug: "cabeceras", title: "Cabeceras" },
      { slug: "api", title: "API de administración" },
      { slug: "servidor", title: "Configuración del servidor" },
    ],
  },
] as const satisfies readonly DocsSection[];

export interface DocsSection {
  slug: string;
  title: string;
  pages: readonly { slug: string; title: string; children?: readonly DocsSubpage[] }[];
}

/** A page that hangs from another one: the menu's third level, listed in groups. */
export interface DocsSubpage {
  slug: string;
  title: string;
  group: string;
  /** The connector it documents, by kind, for its logo. */
  connector?: string;
}

/** A page with its place in the portal, as the layout needs it. */
export interface DocsPageEntry {
  section: string;
  sectionTitle: string;
  slug: string;
  title: string;
  /** Where it lives: /docs/<section>/<page>, or /docs/<section>/<page>/<subpage>. */
  path: string;
  /** For a subpage, the page it hangs from, as the search names its place. */
  parentTitle?: string;
  connector?: string;
}

/** Every page in reading order, for previous/next links and the search. */
export const PAGES: DocsPageEntry[] = SECTIONS.flatMap((section) =>
  section.pages.flatMap((page): DocsPageEntry[] => {
    const entry = {
      section: section.slug,
      sectionTitle: section.title,
      slug: page.slug,
      title: page.title,
      path: `/docs/${section.slug}/${page.slug}`,
    };
    const children = "children" in page ? page.children : [];
    return [
      entry,
      ...children.map((child) => ({
        section: section.slug,
        sectionTitle: section.title,
        slug: `${page.slug}/${child.slug}`,
        title: child.title,
        path: `${entry.path}/${child.slug}`,
        parentTitle: page.title,
        connector: child.connector,
      })),
    ];
  }),
);

/** The page the portal opens on. */
export const FIRST_PAGE = PAGES[0]!;

/** What an .mdx page module exports: the page itself and, optionally, its one-line summary. */
export interface DocsModule {
  default: ComponentType;
  description?: string;
}

/**
 * The pages' modules, each loaded only when it is opened. The keys are paths relative to this
 * file: ../../docs/<section>/<page>.mdx, and ../../docs/<section>/<page>/<subpage>.mdx.
 */
const modules = import.meta.glob<DocsModule>("../../docs/**/*.mdx");

/** The source of every page, loaded together the first time the search opens. */
const sources = import.meta.glob<string>("../../docs/**/*.mdx", {
  query: "?raw",
  import: "default",
});

const key = (page: Pick<DocsPageEntry, "section" | "slug">) =>
  `../../docs/${page.section}/${page.slug}.mdx`;

export function findPage(section: string | undefined, slug: string | undefined) {
  return PAGES.find((page) => page.section === section && page.slug === slug);
}

export function loadPage(page: DocsPageEntry): Promise<DocsModule> | undefined {
  return modules[key(page)]?.();
}

export function hasPage(page: DocsPageEntry): boolean {
  return key(page) in modules;
}

/** Every page with its text, for the search. */
export async function loadSources(): Promise<{ page: DocsPageEntry; text: string }[]> {
  return Promise.all(
    PAGES.map(async (page) => ({ page, text: (await sources[key(page)]?.()) ?? "" })),
  );
}
