import type { ComponentType, SVGProps } from "react";

import {
  FeatureAuth,
  FeatureContract,
  FeatureDocs,
  FeaturePortability,
  FeatureTemplates,
  IconBolt,
  IconCode,
  IconNetwork,
  IconPlay,
  IconPulse,
  IconServer,
  IconTerminal,
  IconWebhook,
  NavAccount,
  NavAdmin,
  NavConsole,
  NavDocs,
  NavEndpoints,
  NavInspector,
  NavResources,
  NavScenarios,
  NavSettings,
  NavSnapshots,
  NavStreams,
  NavWebhooks,
  TabData,
  TabHeaders,
} from "@/components/icons";

type Icon = ComponentType<SVGProps<SVGSVGElement>>;

/**
 * The icon of each page, by its path inside the portal: the ones the console uses for the same
 * things, so a reader recognises a feature here and there. Use cases take the icons of their
 * cards on the landing.
 */
export const PAGE_ICONS: Readonly<Record<string, Icon>> = {
  "empezar/introduccion": NavDocs,
  "empezar/instalacion": IconTerminal,
  "empezar/primer-proyecto": IconPlay,

  "funciones/recursos": NavResources,
  "funciones/endpoints": NavEndpoints,
  "funciones/plantillas": FeatureTemplates,
  "funciones/escenarios": NavScenarios,
  "funciones/streams": NavStreams,
  "funciones/webhooks": NavWebhooks,
  "funciones/conectores": IconNetwork,
  "funciones/snapshots": NavSnapshots,
  "funciones/inspector": NavInspector,
  "funciones/consola": NavConsole,
  "funciones/documentacion": FeatureDocs,
  "funciones/importar-exportar": FeaturePortability,
  "funciones/autenticacion": FeatureAuth,
  "funciones/configuracion": NavSettings,
  "funciones/cuenta": NavAccount,
  "funciones/administracion": NavAdmin,

  "casos-de-uso/microservicios": IconNetwork,
  "casos-de-uso/app-movil": NavEndpoints,
  "casos-de-uso/pagos": IconWebhook,
  "casos-de-uso/bolsa-de-valores": IconBolt,
  "casos-de-uso/sdk": IconCode,
  "casos-de-uso/dashboard": IconPulse,
  "casos-de-uso/pruebas-e2e": IconTerminal,
  "casos-de-uso/demo": IconPlay,

  "referencia/generadores": TabData,
  "referencia/cabeceras": TabHeaders,
  "referencia/api": FeatureContract,
  "referencia/servidor": IconServer,
};

/** A page's icon, or the documentation's own when it has none listed. */
export const iconOf = (section: string, page: string): Icon =>
  PAGE_ICONS[`${section}/${page}`] ?? NavDocs;
