import type { ComponentType, SVGProps } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import {
  IconChevronRight,
  NavEndpoints,
  NavResources,
  NavScenarios,
  NavStreams,
  NavWebhooks,
} from "@/components/icons";
import { ActionPills } from "@/components/ui/ActionPills";
import { HelpHint } from "@/components/ui/HelpHint";
import { cn } from "@/lib/cn";

type Icon = ComponentType<SVGProps<SVGSVGElement>>;

type ActionKey = "rest" | "custom" | "realtime" | "notify" | "failures";

/** The main things a project is for; each page offers its own, more specific ones. */
const ACTIONS: { key: ActionKey; icon: Icon; to: string }[] = [
  { key: "rest", icon: NavResources, to: "resources?new=1" },
  { key: "custom", icon: NavEndpoints, to: "endpoints?new=1" },
  { key: "realtime", icon: NavStreams, to: "streams?new=1" },
  { key: "notify", icon: NavWebhooks, to: "webhooks?new=1" },
  { key: "failures", icon: NavScenarios, to: "scenarios?new=1&preset=FLAKY_SERVER" },
];

/**
 * What people come to do, said as the goal and not as the section: a question, and the answers
 * as pills, each going straight to where it is done (with the dialog to create it open).
 */
export function QuickActions({ base }: { base: string }) {
  const { t } = useTranslation();
  return (
    <section aria-labelledby="actions-title" className="flex flex-col gap-5">
      <h2 id="actions-title" className="text-[15px] font-semibold">
        {t("overview.actions.title")}
      </h2>
      <ActionPills
        label={t("overview.actions.title")}
        items={ACTIONS.map(({ key, icon, to }) => ({
          key,
          icon,
          to: `${base}/${to}`,
          label: t(`overview.actions.items.${key}.title`),
          hint: t(`overview.actions.items.${key}.hint`),
        }))}
      />
    </section>
  );
}

export interface Idea {
  key: string;
  text: string;
  action: string;
  to: string;
  tone?: "default" | "warning";
}

/**
 * A few suggestions from how the project stands, as a light list beside the question: a line of
 * the brand on the left, each idea and the step that follows it. No card either.
 */
export function Ideas({ ideas }: { ideas: Idea[] }) {
  const { t } = useTranslation();
  return (
    <section aria-labelledby="ideas-title" className="flex flex-col gap-5">
      <span className="flex items-center gap-1.5">
        <h2 id="ideas-title" className="text-[15px] font-semibold">
          {t("overview.ideas.title")}
        </h2>
        <HelpHint label={t("overview.ideas.title")}>{t("overview.ideas.help")}</HelpHint>
      </span>
      {ideas.length === 0 ? (
        <p className="text-sm text-fg-subtle">{t("overview.ideas.none")}</p>
      ) : (
        <ul className="flex flex-col gap-3 border-l-2 border-brand/30 pl-4">
          {ideas.map((idea) => (
            <li key={idea.key}>
              <p
                className={cn(
                  "text-sm leading-relaxed",
                  idea.tone === "warning" ? "text-fg" : "text-fg-muted",
                )}
              >
                {idea.tone === "warning" && (
                  <span
                    aria-hidden
                    className="mr-2 inline-block size-1.5 rounded-full bg-warning align-middle"
                  />
                )}
                {idea.text}{" "}
                <Link
                  to={idea.to}
                  className="inline-flex items-center gap-0.5 font-medium whitespace-nowrap text-brand-text hover:underline"
                >
                  {idea.action}
                  <IconChevronRight className="size-3.5" aria-hidden />
                </Link>
              </p>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
