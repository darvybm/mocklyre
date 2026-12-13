import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import {
  FeatureAuth,
  FeatureContract,
  FeatureDocs,
  FeatureInspector,
  FeatureLatency,
  FeatureLocale,
  FeaturePortability,
  FeatureRules,
  FeatureSnapshots,
  FeatureTemplates,
  IconArrowRight,
  IconCollection,
  IconLink,
  IconShield,
  IconStartTemplate,
  NavScenarios,
  NavWebhooks,
} from "@/components/icons";

import { DOCS_PATH } from "@/lib/links";

/**
 * Everything else the platform does, one small card each: an icon, a name and one line. Ordered
 * from what a visitor tries first (watching requests, slowing them down) to what a team needs
 * later (sharing, moving projects around).
 */
const FEATURES = [
  { key: "inspector", icon: FeatureInspector },
  { key: "latency", icon: FeatureLatency },
  { key: "rules", icon: FeatureRules },
  { key: "scenarios", icon: NavScenarios },
  { key: "auth", icon: FeatureAuth },
  { key: "checks", icon: IconShield },
  { key: "templates", icon: FeatureTemplates },
  { key: "relations", icon: IconLink },
  { key: "locale", icon: FeatureLocale },
  { key: "contract", icon: FeatureContract },
  { key: "webhooks", icon: NavWebhooks },
  { key: "snapshots", icon: FeatureSnapshots },
  { key: "collections", icon: IconCollection },
  { key: "projectTemplates", icon: IconStartTemplate },
  { key: "portability", icon: FeaturePortability },
  { key: "docs", icon: FeatureDocs },
] as const;

/**
 * "Y todo lo demás": the supporting features as a grid of small cards, to scan at a glance. Hovering a feature lifts it off the sheet and turns it
 * the orange of the "any shape" section, with the same ink.
 */
export function FeatureGrid() {
  const { t } = useTranslation();

  return (
    <div className="flex flex-col gap-10">
      {/*
        The heading spans the width: the headline on the left, the description and the way into
        the docs on the right, so the block does not leave half the row empty above the grid.
      */}
      <header className="flex flex-col gap-5 px-1 lg:flex-row lg:items-end lg:justify-between lg:gap-16">
        <h3 className="max-w-xl text-[clamp(30px,3vw,40px)] leading-[1.1] font-semibold tracking-[-0.03em]">
          {t("landing.features.title")}{" "}
          <span className="font-medium text-fg-subtle">{t("landing.features.highlight")}</span>
        </h3>
        <div className="flex max-w-md flex-col gap-4">
          <p className="text-[15px] leading-relaxed text-fg-muted">
            {t("landing.features.description")}
          </p>
          <Link
            to={DOCS_PATH}
            className="group inline-flex items-center gap-2 self-start text-sm font-semibold text-fg transition-colors hover:text-brand"
          >
            {t("landing.features.explore")}
            <IconArrowRight
              aria-hidden
              className="size-4 transition-transform duration-150 group-hover:translate-x-1"
            />
          </Link>
        </div>
      </header>
      <ul className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        {FEATURES.map(({ key, icon: Icon }) => (
          <li
            key={key}
            className="group flex flex-col gap-3 rounded-2xl border border-white/8 bg-white/3 p-5 transition-[translate,background-color,border-color,box-shadow] duration-300 ease-out hover:-translate-y-1 hover:border-[#E66933] hover:bg-[#E66933] hover:shadow-[0_14px_30px_-10px_rgb(0_0_0/0.6)] motion-reduce:hover:translate-y-0"
          >
            <Icon
              className="size-[22px] shrink-0 text-fg-subtle transition-colors duration-300 group-hover:text-[#0E1116]"
              aria-hidden
            />
            <span className="flex flex-col gap-1">
              <span className="text-[15px] font-semibold tracking-tight text-fg transition-colors duration-300 group-hover:text-[#0E1116]">
                {t(`landing.features.${key}.title`)}
              </span>
              <span className="text-[13px] leading-5 text-pretty text-fg-muted transition-colors duration-300 group-hover:text-[#2A1A12]">
                {t(`landing.features.${key}.description`)}
              </span>
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}
