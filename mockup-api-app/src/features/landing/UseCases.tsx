import type { ComponentType, SVGProps } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import {
  IconArrowRight,
  IconBolt,
  IconCode,
  IconNetwork,
  IconPlay,
  IconPulse,
  IconTerminal,
  IconWebhook,
  NavEndpoints,
} from "@/components/icons";
import { DOCS_PATH } from "@/lib/links";

type Icon = ComponentType<SVGProps<SVGSVGElement>>;

/**
 * Whole projects where Mocklyre fits, each with the features it leans on. Written as the
 * situation a developer is in, not as a product category.
 */
const PROJECTS: {
  key: "microservices" | "mobile" | "payments" | "stocks" | "sdk" | "dashboard" | "qa" | "demo";
  icon: Icon;
  tags: string[];
  /** Its tutorial in the documentation portal. */
  guide: string;
}[] = [
  {
    key: "microservices",
    icon: IconNetwork,
    tags: ["Kafka", "RabbitMQ", "Escenarios"],
    guide: "microservicios",
  },
  { key: "mobile", icon: NavEndpoints, tags: ["CRUD", "Datos realistas"], guide: "app-movil" },
  { key: "payments", icon: IconWebhook, tags: ["Webhooks firmados", "Reglas"], guide: "pagos" },
  { key: "stocks", icon: IconBolt, tags: ["Streams", "Escenarios"], guide: "bolsa-de-valores" },
  { key: "sdk", icon: IconCode, tags: ["Respuestas condicionales", "Errores"], guide: "sdk" },
  { key: "dashboard", icon: IconPulse, tags: ["SSE", "WebSocket"], guide: "dashboard" },
  { key: "qa", icon: IconTerminal, tags: ["Escenarios", "Snapshots"], guide: "pruebas-e2e" },
  { key: "demo", icon: IconPlay, tags: ["Datos realistas", "Snapshots"], guide: "demo" },
];

/** The small problems of every day, each with the feature that solves it. */
const PROBLEMS = ["rows", "slow", "token", "staging", "empty", "webhook"] as const;

/**
 * "Todo lo que necesitas está en Mocklyre": where it is used. First whole projects, as cards that
 * lead to their guide; then everyday problems, one line each, as quick proof that it is worth
 * having around. Each card opens its tutorial in the documentation portal.
 */
export function UseCases() {
  const { t } = useTranslation();

  return (
    <section
      id="casos-de-uso"
      aria-labelledby="use-cases-title"
      className="flex scroll-mt-24 flex-col gap-12"
    >
      <div className="flex flex-col gap-5 px-1 lg:flex-row lg:items-end lg:justify-between lg:gap-16">
        <h2
          id="use-cases-title"
          className="text-[clamp(34px,3.6vw,48px)] leading-[1.04] font-semibold tracking-[-0.045em]"
        >
          {t("landing.useCases.title")}
          <br />
          <span className="text-brand">{t("landing.useCases.titleSecondLine")}</span>
        </h2>
        <p className="max-w-md text-[17px] leading-relaxed text-fg-muted lg:pb-1.5">
          {t("landing.useCases.description")}
        </p>
      </div>

      <ul className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {PROJECTS.map(({ key, icon: ProjectIcon, tags, guide }) => (
          <li key={key}>
            <Link
              to={`${DOCS_PATH}/casos-de-uso/${guide}`}
              className="group flex h-full flex-col gap-4 rounded-2xl bg-surface p-6 shadow-card transition-shadow duration-200 hover:shadow-card-hover"
            >
              <span className="grid size-10 place-items-center rounded-xl bg-brand-soft text-brand-soft-fg">
                <ProjectIcon className="size-5" aria-hidden />
              </span>
              <span className="flex flex-col gap-2">
                <span className="text-[17px] leading-snug font-semibold tracking-[-0.01em] text-fg">
                  {t(`landing.useCases.projects.${key}.title`)}
                </span>
                <span className="text-sm leading-relaxed text-fg-muted">
                  {t(`landing.useCases.projects.${key}.text`)}
                </span>
              </span>
              <span className="mt-auto flex flex-wrap gap-1.5">
                {tags.map((tag) => (
                  <span
                    key={tag}
                    className="rounded-md bg-subtle px-2 py-0.5 font-mono text-[11px] text-fg-muted"
                  >
                    {tag}
                  </span>
                ))}
              </span>
              <span className="flex items-center gap-1.5 text-sm font-medium text-brand-text">
                {t("landing.useCases.guide")}
                <IconArrowRight
                  className="size-4 transition-transform duration-150 group-hover:translate-x-[3px]"
                  aria-hidden
                />
              </span>
            </Link>
          </li>
        ))}
      </ul>

      <div className="flex flex-col gap-5 px-1">
        <h3 className="text-xl font-semibold tracking-[-0.02em]">
          {t("landing.useCases.problemsTitle")}
        </h3>
        <ul className="grid gap-x-10 border-t border-line md:grid-cols-2 lg:grid-cols-3">
          {PROBLEMS.map((key) => (
            <li
              key={key}
              className="flex flex-col gap-2 border-b border-line py-4 text-[15px] text-fg"
            >
              {t(`landing.useCases.problems.${key}.problem`)}
              <span className="flex items-center gap-2 text-sm text-fg-muted">
                <IconArrowRight className="size-3.5 shrink-0 text-brand" aria-hidden />
                {t(`landing.useCases.problems.${key}.solution`)}
              </span>
            </li>
          ))}
        </ul>
      </div>
    </section>
  );
}
