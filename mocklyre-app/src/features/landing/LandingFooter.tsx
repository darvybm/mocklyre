import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { Logo } from "@/components/brand/Logo";
import { DOCS_PATH, GITHUB_URL } from "@/lib/links";

export function LandingFooter() {
  const { t } = useTranslation();
  const link = "text-fg-muted transition-colors hover:text-fg";

  return (
    <footer className="flex flex-col text-sm">
      <div className="flex flex-col gap-6 py-10 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex flex-col gap-2">
          <div className="flex items-center gap-3">
            <Logo className="h-6" />
            <span className="border-l border-line pl-3 text-fg-subtle">
              {t("landing.footer.license")}
            </span>
          </div>
          <span className="text-xs text-fg-subtle">{t("landing.footer.icons")}</span>
        </div>
        <nav aria-label={t("landing.footer.links")}>
          <ul className="flex flex-wrap gap-6">
            <li>
              <a href={GITHUB_URL} target="_blank" rel="noreferrer" className={link}>
                GitHub
              </a>
            </li>
            <li>
              <Link to={DOCS_PATH} className={link}>
                {t("landing.nav.docs")}
              </Link>
            </li>
            <li>
              <Link to="/login" className={link}>
                {t("landing.signIn")}
              </Link>
            </li>
          </ul>
        </nav>
      </div>
    </footer>
  );
}
