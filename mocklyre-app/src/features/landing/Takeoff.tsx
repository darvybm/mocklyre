import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { Bird } from "@/components/brand/Bird";
import { IconGithub } from "@/components/icons";
import { GITHUB_URL } from "@/lib/links";

/** Chunky buttons that press down on hover, the same as the hero's. */
const pressable =
  "group inline-flex h-12 items-center gap-2.5 rounded-[14px] border-[1.5px] px-5 text-[15px] font-semibold transition-[transform,box-shadow] duration-150 hover:translate-y-0.5";

/**
 * The close of the dark band: the bird taking off at the end of a dotted trail that rises from the
 * bottom left, beside the last call to action. It sits inside the band, whose tokens are the dark
 * ones in both themes.
 */
export function Takeoff() {
  const { t } = useTranslation();

  return (
    <div className="flex flex-col items-center gap-12 border-t border-[#2C323B] px-2 pt-20 pb-4 md:flex-row md:justify-center lg:pt-24">
      <svg
        viewBox="0 0 420 260"
        aria-hidden
        className="block h-auto w-full max-w-[380px] shrink overflow-visible text-[#EDEFF3]"
      >
        <path
          d="M20 230C90 200 120 120 200 140C260 155 270 90 300 70"
          fill="none"
          stroke="#3A414C"
          strokeWidth={5}
          strokeLinecap="round"
          strokeDasharray="0.1 16"
        />
        <Bird x={270} y={-20} width={170} rotate={-8} eye="#F0814F" />
      </svg>

      <div className="flex max-w-[520px] flex-col gap-[18px]">
        <h2 className="text-[clamp(32px,3.4vw,46px)] leading-[1.08] font-bold tracking-[-0.04em] text-balance">
          {t("landing.takeoff.title")}
        </h2>
        <p className="max-w-[440px] text-base leading-relaxed text-fg-muted">
          {t("landing.takeoff.description")}
        </p>
        <div className="mt-1.5 flex flex-wrap gap-3">
          <Link
            to="/app"
            className={`${pressable} border-press-brand bg-brand text-brand-fg shadow-[0_4px_0_var(--color-press-brand)] hover:shadow-[0_2px_0_var(--color-press-brand)]`}
          >
            {t("landing.hero.openConsole")}
          </Link>
          <a
            href={GITHUB_URL}
            target="_blank"
            rel="noreferrer"
            className={`${pressable} border-line-strong text-fg transition-colors hover:border-fg-subtle`}
          >
            <IconGithub className="size-[18px]" aria-hidden />
            {t("landing.hero.viewOnGithub")}
            <span className="sr-only">{t("landing.hero.opensInNewTab")}</span>
          </a>
        </div>
      </div>
    </div>
  );
}
