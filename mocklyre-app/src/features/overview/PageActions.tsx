import type { ComponentType, SVGProps } from "react";
import { useTranslation } from "react-i18next";
import { useSearchParams } from "react-router";

import {
  FeatureLatency,
  IconCode,
  IconFile,
  IconLink,
  IconShield,
  IconStartImport,
  IconStartTemplate,
  IconTerminal,
  NavEndpoints,
  NavResources,
  NavScenarios,
  NavStreams,
  NavWebhooks,
  TabData,
} from "@/components/icons";
import { ActionPills } from "@/components/ui/ActionPills";
import { Dialog } from "@/components/ui/Dialog";
import { TemplateGalleryDialog } from "@/features/templates/TemplateGalleryDialog";
import type { Gallery } from "@/features/templates/api";
import { DOCS_PATH } from "@/lib/links";

type Icon = ComponentType<SVGProps<SVGSVGElement>>;

export type ActionPage = "resources" | "endpoints" | "streams" | "webhooks" | "scenarios";

/**
 * What each page offers, as goals: the first ones open its create dialog already set up (a start,
 * a template, a preset) or its import; the last ones lead to the docs that explain the rest. A
 * relative `to` stays on the page; one starting with "/" leaves it.
 */
const ACTIONS = {
  resources: [
    { key: "api", label: "pageActions.resources.api", icon: NavResources, to: "?new=1" },
    {
      key: "templates",
      label: "pageActions.resources.templates",
      icon: IconStartTemplate,
      to: "?templates=1",
    },
    { key: "json", label: "pageActions.resources.json", icon: IconCode, to: "?new=1&start=json" },
    { key: "data", label: "pageActions.resources.data", icon: TabData, to: "?new=1&use=data" },
    {
      key: "openapi",
      label: "pageActions.resources.openapi",
      icon: IconStartImport,
      to: "?import=openapi",
    },
    {
      key: "relations",
      label: "pageActions.resources.relations",
      icon: IconLink,
      to: `${DOCS_PATH}/funciones/recursos#relaciones-con-expand`,
    },
  ],
  endpoints: [
    { key: "custom", label: "pageActions.endpoints.custom", icon: NavEndpoints, to: "?new=1" },
    {
      key: "templates",
      label: "pageActions.endpoints.templates",
      icon: IconStartTemplate,
      to: "?templates=1",
    },
    { key: "curl", label: "pageActions.endpoints.curl", icon: IconTerminal, to: "?import=curl" },
    {
      key: "postman",
      label: "pageActions.endpoints.postman",
      icon: IconFile,
      to: "?import=postman",
    },
    {
      key: "resource",
      label: "pageActions.endpoints.resource",
      icon: NavResources,
      to: `${DOCS_PATH}/funciones/endpoints#datos-de-un-recurso`,
    },
    {
      key: "tests",
      label: "pageActions.endpoints.tests",
      icon: IconShield,
      to: `${DOCS_PATH}/funciones/endpoints#para-tus-pruebas`,
    },
  ],
  streams: [
    {
      key: "STOCKS",
      label: "pageActions.streams.STOCKS",
      icon: NavStreams,
      to: "?new=1&template=STOCKS",
    },
    {
      key: "SENSORS",
      label: "pageActions.streams.SENSORS",
      icon: NavStreams,
      to: "?new=1&template=SENSORS",
    },
    {
      key: "ORDERS",
      label: "pageActions.streams.ORDERS",
      icon: NavStreams,
      to: "?new=1&template=ORDERS",
    },
    { key: "GPS", label: "pageActions.streams.GPS", icon: NavStreams, to: "?new=1&template=GPS" },
    {
      key: "fromResource",
      label: "pageActions.streams.fromResource",
      icon: NavResources,
      to: `${DOCS_PATH}/funciones/streams#fuentes`,
    },
  ],
  webhooks: [
    { key: "new", label: "pageActions.webhooks.new", icon: NavWebhooks, to: "?new=1" },
    {
      key: "templates",
      label: "pageActions.webhooks.templates",
      icon: IconStartTemplate,
      to: "?templates=1",
    },
    {
      key: "signature",
      label: "pageActions.webhooks.signature",
      icon: IconShield,
      to: `${DOCS_PATH}/funciones/webhooks#firma`,
    },
    {
      key: "chaos",
      label: "pageActions.webhooks.chaos",
      icon: FeatureLatency,
      to: `${DOCS_PATH}/funciones/webhooks#caos`,
    },
  ],
  scenarios: [
    {
      key: "SLOW_NETWORK",
      label: "pageActions.scenarios.SLOW_NETWORK",
      icon: NavScenarios,
      to: "?new=1&preset=SLOW_NETWORK",
    },
    {
      key: "FLAKY_SERVER",
      label: "pageActions.scenarios.FLAKY_SERVER",
      icon: NavScenarios,
      to: "?new=1&preset=FLAKY_SERVER",
    },
    {
      key: "EMPTY_DATA",
      label: "pageActions.scenarios.EMPTY_DATA",
      icon: NavScenarios,
      to: "?new=1&preset=EMPTY_DATA",
    },
    {
      key: "EXPIRED_TOKEN",
      label: "pageActions.scenarios.EXPIRED_TOKEN",
      icon: NavScenarios,
      to: "?new=1&preset=EXPIRED_TOKEN",
    },
    {
      key: "SALE_DAY",
      label: "pageActions.scenarios.SALE_DAY",
      icon: NavScenarios,
      to: "?new=1&preset=SALE_DAY",
    },
  ],
} as const satisfies Record<
  ActionPage,
  readonly { key: string; label: string; icon: Icon; to: string }[]
>;

/** The pages with a template gallery, and the gallery each one shows. */
const GALLERIES: Partial<Record<ActionPage, Gallery>> = {
  resources: "resource",
  endpoints: "endpoint",
  webhooks: "webhook",
};

/**
 * A page's own actions, as pills under its title, without a heading of their own. On the pages
 * that have templates it also holds their gallery, open while the URL says ?templates=1, so the
 * pill and the link in the "new" dialog both reach it.
 */
export function PageActions({ page, projectId }: { page: ActionPage; projectId: string }) {
  const { t } = useTranslation();
  const [params, setParams] = useSearchParams();
  const base = `/app/projects/${projectId}/${page}`;
  const gallery = GALLERIES[page];
  const galleryOpen = gallery !== undefined && params.get("templates") === "1";
  const closeGallery = () =>
    setParams(
      (current) => {
        const next = new URLSearchParams(current);
        next.delete("templates");
        return next;
      },
      { replace: true },
    );

  return (
    <>
      <ActionPills
        label={t("pageActions.label")}
        items={ACTIONS[page].map(({ key, label, icon, to }) => ({
          key,
          icon,
          to: to.startsWith("?") ? `${base}${to}` : to,
          label: t(label),
        }))}
      />
      {gallery && (
        <Dialog open={galleryOpen} onOpenChange={(open) => !open && closeGallery()}>
          {galleryOpen && (
            <TemplateGalleryDialog projectId={projectId} gallery={gallery} onDone={closeGallery} />
          )}
        </Dialog>
      )}
    </>
  );
}
