"use client";

import { useRef, type FormEvent, type ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Link } from "@/components/ui/link";
import { PasswordInput } from "@/components/ui/password-input";
import { loginText } from "@/content/login";
import { routes } from "@/lib/routes";
import { signUpHref, withNextPath } from "@/lib/safe-next-path";

export type PasswordErrors = Partial<Record<"identifier" | "password", string>>;

export type PasswordFormProps = {
  identifier: string;
  password: string;
  errors: PasswordErrors;
  onIdentifierChange: (value: string) => void;
  onPasswordChange: (value: string) => void;
  /** Resolves to the errors found, so the first field with one can take the focus. */
  onSubmit: () => Promise<PasswordErrors | undefined>;
  busy: boolean;
  /** A 429 is counting down. */
  blocked: boolean;
  banner: ReactNode;
  next?: string;
};

/**
 * The password tab of D-B2 (2215:474): email or mobile number, password, "Forgot password?",
 * "Login" and "New here? Create an account". "Remember me" is not built: every login lasts up to
 * 30 days. "Continue with Google" is not shown while the googleLogin switch is off.
 */
export function PasswordForm({
  identifier,
  password,
  errors,
  onIdentifierChange,
  onPasswordChange,
  onSubmit,
  busy,
  blocked,
  banner,
  next,
}: PasswordFormProps) {
  const form = useRef<HTMLFormElement>(null);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const found = await onSubmit();
    const first =
      found &&
      (["identifier", "password"] as const).find((field) => found[field]);
    if (first)
      form.current
        ?.querySelector<HTMLElement>(`[data-field="${first}"]`)
        ?.focus();
  }

  const filled = identifier.trim() !== "" && password !== "";

  return (
    // The fields have no `name`: a submit before JavaScript has loaded sends nothing anywhere.
    <form
      ref={form}
      noValidate
      onSubmit={handleSubmit}
      className="flex flex-col gap-5"
    >
      <Input
        data-field="identifier"
        label={loginText.identifier}
        autoComplete="username"
        autoCapitalize="none"
        spellCheck={false}
        maxLength={254}
        value={identifier}
        error={errors.identifier}
        onChange={(event) => onIdentifierChange(event.target.value)}
      />
      <PasswordInput
        data-field="password"
        label={loginText.password}
        autoComplete="current-password"
        maxLength={256}
        value={password}
        error={errors.password}
        onChange={(event) => onPasswordChange(event.target.value)}
      />
      <p className="flex justify-end text-body-sm leading-tight">
        <Link href={withNextPath(routes.forgotPassword, next)}>
          {loginText.forgotPassword}
        </Link>
      </p>

      {banner}

      <Button
        type="submit"
        fullWidth
        loading={busy}
        loadingText={loginText.submitting}
        disabled={!filled || blocked}
      >
        {loginText.submit}
      </Button>

      <p className="text-body-sm leading-tight text-muted">
        {loginText.newHere}{" "}
        <Link href={signUpHref(next)}>{loginText.createAccount}</Link>
      </p>
    </form>
  );
}
