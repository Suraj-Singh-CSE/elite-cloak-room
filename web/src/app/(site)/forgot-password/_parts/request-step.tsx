"use client";

import { useRef, type FormEvent, type ReactNode } from "react";
import NextLink from "next/link";
import { ArrowLeft } from "lucide-react";
import { StepHeading } from "@/components/auth/form-parts";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { forgotPasswordText as text } from "@/content/login";
import { prefetchFor } from "@/lib/routes";
import { loginLink } from "@/lib/safe-next-path";

export type RequestStepProps = {
  identifier: string;
  error?: string;
  onChange: (value: string) => void;
  /** Resolves to the error found, so the field can take the focus. */
  onSubmit: () => Promise<string | undefined>;
  busy: boolean;
  blocked: boolean;
  banner: ReactNode;
  next?: string;
  focusOnShow: boolean;
};

/** Step 1 (D-B4, 2221:294): the registered mobile number or email, and "Send code". */
export function RequestStep({
  identifier,
  error,
  onChange,
  onSubmit,
  busy,
  blocked,
  banner,
  next,
  focusOnShow,
}: RequestStepProps) {
  const input = useRef<HTMLInputElement>(null);
  const back = loginLink(next);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (await onSubmit()) input.current?.focus();
  }

  return (
    // The field has no `name`: a submit before JavaScript has loaded sends nothing anywhere.
    <form noValidate onSubmit={handleSubmit} className="flex flex-col gap-5">
      <StepHeading title={text.request.title} focusOnShow={focusOnShow}>
        <p>{text.request.subtitle}</p>
      </StepHeading>

      <Input
        ref={input}
        label={text.request.identifier}
        autoComplete="username"
        autoCapitalize="none"
        spellCheck={false}
        maxLength={254}
        value={identifier}
        error={error}
        onChange={(event) => onChange(event.target.value)}
      />

      {banner}

      <Button
        type="submit"
        fullWidth
        loading={busy}
        loadingText={text.request.submitting}
        disabled={identifier.trim() === "" || blocked}
      >
        {text.request.submit}
      </Button>

      <NextLink
        href={back}
        prefetch={prefetchFor(back)}
        className="flex w-fit items-center gap-1 rounded-xs text-body-sm leading-tight font-bold text-muted hover:text-navy"
      >
        <ArrowLeft aria-hidden="true" size={14} strokeWidth={2.5} />
        {text.backToLogin}
      </NextLink>
    </form>
  );
}
