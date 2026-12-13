import type { TFunction } from "i18next";
import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { useForm, useWatch, type FieldErrors } from "react-hook-form";
import { useTranslation } from "react-i18next";
import { Link, Navigate, useSearchParams } from "react-router";

import { FoldsPattern } from "@/components/brand/FoldsPattern";
import { Logo } from "@/components/brand/Logo";
import {
  IconArrowLeft,
  IconError,
  IconEye,
  IconEyeClosed,
  IconInfo,
  IconLock,
  IconUser,
} from "@/components/icons";
import { ThemeToggle } from "@/components/layout/ThemeToggle";
import { Field } from "@/components/ui/Field";
import { HelpHint } from "@/components/ui/HelpHint";
import { Input } from "@/components/ui/Input";
import { FullPageLoader } from "@/components/ui/Loader";
import { FrameLines } from "@/features/landing/FrameLines";
import { ApiError, NETWORK_ERROR } from "@/lib/api/api-error";
import { cn } from "@/lib/cn";

import { useLogin, useSession } from "./api";
import { ForgotPassword } from "./ForgotPassword";
import { LoginDecor } from "./LoginDecor";
import {
  isValidationKey,
  loginSchema,
  PASSWORD_MAX_LENGTH,
  USERNAME_MAX_LENGTH,
  type LoginValues,
} from "./login-schema";
import { redirectTarget } from "./redirect";

/** Taller inputs with room for the leading icon. */
const INPUT = "h-12 rounded-xl bg-canvas pl-11 text-[15px]";

const MAX_LENGTHS: Record<keyof LoginValues, number> = {
  username: USERNAME_MAX_LENGTH,
  password: PASSWORD_MAX_LENGTH,
};

export function LoginPage() {
  const { t } = useTranslation();
  const [searchParams] = useSearchParams();
  const session = useSession();
  const login = useLogin();

  const [showPassword, setShowPassword] = useState(false);
  const [remember, setRemember] = useState(false);
  const form = useForm<LoginValues>({
    resolver: zodResolver(loginSchema),
    defaultValues: { username: "", password: "" },
  });
  const username = useWatch({ control: form.control, name: "username" });

  if (session.isPending) {
    return <FullPageLoader label={t("common.loading")} />;
  }

  if (session.data) {
    return <Navigate to={redirectTarget(searchParams)} replace />;
  }

  const onSubmit = form.handleSubmit((values) => {
    login.mutate(
      { ...values, rememberMe: remember },
      {
        onError: (error) => {
          // Field errors from the server land next to their input; the rest show in the banner.
          if (error instanceof ApiError) {
            for (const { field, message } of error.fieldErrors) {
              if (field === "username" || field === "password") {
                form.setError(field, { type: "server", message });
              }
            }
          }
          form.resetField("password", { keepError: true });
        },
      },
    );
  });

  const fieldError = (errors: FieldErrors<LoginValues>, name: keyof LoginValues) => {
    const error = errors[name];
    if (!error?.message) {
      return undefined;
    }
    // Client-side messages are translation keys; server messages arrive ready to show.
    return isValidationKey(error.message)
      ? t(error.message, { max: MAX_LENGTHS[name] })
      : error.message;
  };

  const { errors } = form.formState;
  const banner = login.error ? loginErrorBanner(login.error, t) : undefined;

  return (
    <div className="relative flex min-h-dvh flex-col overflow-hidden bg-[linear-gradient(180deg,var(--color-canvas)_0%,var(--color-canvas)_50%,var(--color-warm)_100%)]">
      {/*
        The brand's paper folds behind the card, fading out from its center. Drawn as an SVG
        pattern so its lines take the theme's dot color in light and dark alike.
      */}
      <div
        aria-hidden
        className="pointer-events-none absolute inset-0 mask-[radial-gradient(ellipse_55%_45%_at_50%_46%,#000_0%,transparent_72%)] opacity-70"
      >
        <FoldsPattern />
      </div>
      <FrameLines />
      <LoginDecor />

      <header className="relative z-10 mx-auto flex w-full max-w-[1240px] items-center justify-between px-4 py-5 sm:px-6">
        <Link to="/" aria-label="Mocklyre" className="flex sm:pl-8">
          <Logo className="h-7" />
        </Link>
        <div className="flex items-center gap-2 sm:pr-6">
          <Link
            to="/"
            className="hidden items-center gap-2 rounded-full px-3 py-2 text-sm text-fg-muted transition-colors hover:bg-subtle hover:text-fg sm:inline-flex"
          >
            <IconArrowLeft className="size-4" aria-hidden />
            {t("common.backHome")}
          </Link>
          <ThemeToggle />
        </div>
      </header>

      <main className="relative z-10 flex flex-1 flex-col items-center justify-center px-4 py-10">
        <div className="relative w-full max-w-[440px]">
          {/* Offset dashed frame behind the card, as in the design. */}
          <div
            aria-hidden
            className="absolute inset-0 translate-x-4 -translate-y-4 rounded-[28px] border border-dashed border-line-strong"
          />

          <div className="relative rounded-[28px] bg-surface p-7 shadow-[0_30px_80px_rgb(14_17_22/0.12)] sm:p-10">
            <h1 className="text-[32px] leading-tight font-bold tracking-[-0.03em]">
              {t("auth.login.title")}
            </h1>
            <p className="mt-2 text-[15px] text-fg-muted">{t("auth.login.subtitle")}</p>

            <form
              noValidate
              onSubmit={(event) => void onSubmit(event)}
              className="mt-7 flex flex-col gap-5"
            >
              {banner && (
                <div
                  role="alert"
                  key={login.submittedAt}
                  className="flex animate-pop-in items-start gap-2.5 rounded-2xl border border-danger/15 bg-danger/6 p-3.5"
                >
                  <IconError className="mt-px size-5 shrink-0 text-danger" aria-hidden />
                  <span className="flex flex-col gap-0.5">
                    <span className="text-sm font-semibold text-fg">{banner.title}</span>
                    <span className="text-[13px] leading-5 text-fg-muted">{banner.detail}</span>
                  </span>
                </div>
              )}

              <Field label={t("auth.login.username")} error={fieldError(errors, "username")}>
                {(control) => (
                  <div className="relative">
                    <IconUser
                      aria-hidden
                      className="pointer-events-none absolute top-1/2 left-4 size-[18px] -translate-y-1/2 text-fg-subtle"
                    />
                    <Input
                      {...control}
                      {...form.register("username")}
                      autoComplete="username"
                      autoCapitalize="none"
                      spellCheck={false}
                      className={INPUT}
                    />
                  </div>
                )}
              </Field>

              <Field
                label={t("auth.login.password")}
                error={fieldError(errors, "password")}
                labelAside={<ForgotPassword username={username} />}
              >
                {(control) => (
                  <div className="relative">
                    <IconLock
                      aria-hidden
                      className="pointer-events-none absolute top-1/2 left-4 size-[18px] -translate-y-1/2 text-fg-subtle"
                    />
                    <Input
                      {...control}
                      {...form.register("password")}
                      type={showPassword ? "text" : "password"}
                      autoComplete="current-password"
                      className={cn(INPUT, "pr-12")}
                    />
                    <button
                      type="button"
                      onClick={() => setShowPassword((shown) => !shown)}
                      aria-label={
                        showPassword ? t("auth.login.hidePassword") : t("auth.login.showPassword")
                      }
                      aria-pressed={showPassword}
                      className="absolute top-1/2 right-2 grid size-9 -translate-y-1/2 place-items-center rounded-lg text-fg-subtle transition-colors hover:bg-subtle hover:text-fg"
                    >
                      {showPassword ? (
                        <IconEyeClosed className="size-[18px]" aria-hidden />
                      ) : (
                        <IconEye className="size-[18px]" aria-hidden />
                      )}
                    </button>
                  </div>
                )}
              </Field>

              <label className="flex w-fit cursor-pointer items-center gap-3 text-sm text-fg-muted">
                <input
                  type="checkbox"
                  checked={remember}
                  onChange={(event) => setRemember(event.target.checked)}
                  className="size-4 rounded accent-brand"
                />
                {t("auth.login.remember")}
                <HelpHint label={t("auth.login.remember")}>{t("auth.login.rememberHelp")}</HelpHint>
              </label>

              <button
                type="submit"
                disabled={login.isPending}
                className="mt-1 h-13 w-full rounded-2xl border-[1.5px] border-press-brand bg-brand text-[15px] font-semibold text-brand-fg shadow-[0_4px_0_var(--color-press-brand)] transition-[transform,box-shadow] duration-150 hover:translate-y-0.5 hover:shadow-[0_2px_0_var(--color-press-brand)] disabled:translate-y-0.5 disabled:opacity-80"
              >
                {login.isPending ? t("auth.login.submitting") : t("auth.login.submit")}
              </button>
            </form>

            <p className="mt-6 flex items-center justify-center gap-2 text-center text-xs text-fg-subtle">
              <IconInfo className="size-4 shrink-0" aria-hidden />
              {t("auth.login.accountsNote")}
            </p>
          </div>
        </div>

        <p className="mt-10 flex items-center gap-3 text-[17px] text-fg-muted">
          <span aria-hidden className="inline-flex gap-1">
            {[0, 200, 400].map((delay) => (
              <span
                key={delay}
                className="size-2 animate-blink rounded-full bg-brand"
                style={{ animationDelay: `${delay}ms` }}
              />
            ))}
          </span>
          <span>
            {t("auth.login.taglineStart")}{" "}
            <span className="font-semibold text-brand-text">
              {t("auth.login.taglineHighlight")}
            </span>
            {t("auth.login.taglineEnd")}
          </span>
        </p>
      </main>

      <footer className="relative z-10 py-6 text-center text-xs text-fg-subtle">
        {t("auth.login.license")}
      </footer>
    </div>
  );
}

/** What a failed sign-in shows above the form, or `undefined` when its errors sit by each field. */
function loginErrorBanner(
  error: Error,
  t: TFunction,
): { title: string; detail: string } | undefined {
  if (error instanceof ApiError) {
    if (error.is("invalid-credentials")) {
      return {
        title: t("auth.login.errors.credentials"),
        detail: t("auth.login.invalidCredentials"),
      };
    }
    if (error.is(NETWORK_ERROR)) {
      return { title: t("auth.login.errors.network"), detail: t("errors.network") };
    }
    if (error.fieldErrors.length > 0) {
      return undefined;
    }
  }
  return {
    title: t("auth.login.errors.unexpected"),
    detail: t("auth.login.errors.unexpectedDetail"),
  };
}
