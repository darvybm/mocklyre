import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { Bird } from "@/components/brand/Bird";
import {
  FeatureAuth,
  FeatureDocs,
  FeatureInspector,
  FeatureLatency,
  FeatureRules,
  FeatureSnapshots,
  IconArrowRight,
  IconJson,
  NavEndpoints,
  NavScenarios,
  NavStreams,
  NavWebhooks,
  TabData,
} from "@/components/icons";

import { DOCS_PATH } from "@/lib/links";

import { BandEdge } from "./BandEdge";
import { FrameLines } from "./FrameLines";

/**
 * Background of the orange band. Fixed in both themes, like the dark band after it: it is a brand
 * moment, not a surface, and the ink text on it keeps its contrast either way.
 */
const ANY_SHAPE_COLOR = "#E66933";

/** Ink used on the orange: the brand's darkest tone, never pure black. */
const INK = "#0E1116";

/**
 * What the platform does, as short labels with an icon each, to scan rather than read. Ordered
 * as a project grows: the API itself, how it behaves, then what happens around it. The icons are
 * the ones the app uses for the same things. Each leads to the part of the landing that shows it,
 * or to the documentation when the landing has none.
 */
const HIGHLIGHTS = [
  { key: "crud", icon: IconJson, href: "#recursos" },
  { key: "data", icon: TabData, href: "#generador" },
  { key: "endpoints", icon: NavEndpoints, href: "#endpoints" },
  { key: "rules", icon: FeatureRules, href: "#endpoints" },
  { key: "latency", icon: FeatureLatency, href: `${DOCS_PATH}/funciones/endpoints` },
  { key: "auth", icon: FeatureAuth, href: `${DOCS_PATH}/funciones/autenticacion` },
  { key: "streams", icon: NavStreams, href: "#streaming" },
  { key: "webhooks", icon: NavWebhooks, href: `${DOCS_PATH}/funciones/webhooks` },
  { key: "scenarios", icon: NavScenarios, href: `${DOCS_PATH}/funciones/escenarios` },
  { key: "inspector", icon: FeatureInspector, href: `${DOCS_PATH}/funciones/inspector` },
  { key: "snapshots", icon: FeatureSnapshots, href: `${DOCS_PATH}/funciones/snapshots` },
  { key: "docs", icon: FeatureDocs, href: `${DOCS_PATH}/funciones/documentacion` },
] as const;

/**
 * "Una API. Cualquier forma.": between the hero and the dark band, the platform at a glance. A
 * title and one line on the left; on the right, what it does as a cloud of labels, so a visitor
 * sees its range in seconds and the dark band below explains each part. The origami bird fills
 * the background, very large and faint, as pure decoration.
 */
export function AnyShape() {
  const { t } = useTranslation();

  return (
    <section
      aria-labelledby="any-shape-title"
      className="relative overflow-hidden"
      style={{ backgroundColor: ANY_SHAPE_COLOR, color: INK }}
    >
      <div className="relative">
        {/*
          The bird, much taller than the section and cut by its edges: by the top, and at the bottom
          by the wave, which covers it. Ink at low opacity, so it reads as a watermark behind the
          text; its eye takes the same faint ink.
        */}
        <svg
          aria-hidden
          viewBox="0 0 440 430"
          className="pointer-events-none absolute top-[-45%] left-[-4%] h-[190%] w-auto overflow-visible opacity-[0.09]"
        >
          <Bird x={20} y={20} width={400} rotate={-10} eye="currentColor" />
        </svg>

        <FrameLines />
        <div className="relative mx-auto max-w-frame px-4 sm:px-6">
          <div className="flex flex-col gap-10 py-14 sm:px-8 lg:flex-row lg:items-center lg:gap-16 lg:py-16">
            <div className="flex flex-col gap-4 lg:flex-[0_1_400px]">
              <h2
                id="any-shape-title"
                className="text-[clamp(34px,3.6vw,48px)] leading-[1.04] font-semibold tracking-[-0.045em] whitespace-pre-line"
              >
                {t("landing.anyShape.title")}
              </h2>
              <p className="max-w-[400px] text-[17px] leading-relaxed text-pretty text-[#2A1A12]">
                {t("landing.anyShape.description")}
              </p>
              <a
                href="#como-funciona"
                className="group mt-2 inline-flex h-[46px] items-center gap-2.5 self-start rounded-[13px] px-[18px] text-[15px] font-semibold text-[#FBE9DD] transition-transform duration-150 hover:translate-y-0.5"
                style={{ backgroundColor: INK }}
              >
                {t("landing.anyShape.cta")}
                <IconArrowRight
                  className="size-4 transition-transform duration-150 group-hover:translate-x-[3px]"
                  aria-hidden
                />
              </a>
            </div>

            <ul
              aria-label={t("landing.anyShape.highlights.label")}
              className="flex flex-1 flex-wrap gap-2.5 lg:justify-end"
            >
              {HIGHLIGHTS.map(({ key, icon: Icon, href }) => {
                const toDocs = href.startsWith(DOCS_PATH);
                const className =
                  "group inline-flex items-center gap-2 rounded-full bg-[#FBE9DD]/85 py-2 pr-3.5 pl-3 text-[15px] font-medium shadow-[0_1px_0_rgb(14_17_22/0.12)] transition-colors duration-200 hover:bg-[#0E1116] hover:text-[#FBE9DD] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#0E1116]";
                const content = (
                  <>
                    <Icon className="size-[18px] shrink-0" aria-hidden />
                    {t(`landing.anyShape.highlights.${key}`)}
                    <IconArrowRight
                      className={`size-3.5 shrink-0 opacity-60 transition-[transform,opacity] duration-200 group-hover:opacity-100 ${toDocs ? "-rotate-45 group-hover:translate-x-0.5 group-hover:-translate-y-0.5" : "group-hover:translate-x-[3px]"}`}
                      aria-hidden
                    />
                  </>
                );
                return (
                  <li key={key}>
                    {/*
                      Soft cream pills that turn ink on hover, the arrow sliding forward: easy to
                      read on the orange without shouting. The ones that leave for the docs point up.
                    */}
                    {toDocs ? (
                      <Link to={href} className={className}>
                        {content}
                      </Link>
                    ) : (
                      <a href={href} className={className}>
                        {content}
                      </a>
                    )}
                  </li>
                );
              })}
            </ul>
          </div>
        </div>
      </div>
      {/*
        The wave into the dark band is part of this section, so the bird runs on under it to the
        very end of the orange instead of stopping at a straight cut above the wave.
      */}
      <BandEdge side="top" />
    </section>
  );
}
