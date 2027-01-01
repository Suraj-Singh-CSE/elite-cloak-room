"use client";

import { useId, useRef, type FormEvent, type ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Link } from "@/components/ui/link";
import { loginText } from "@/content/login";
import { signUpHref } from "@/lib/safe-next-path";

const text = loginText.otp;

export type OtpRequestFormProps = {
  mobile: string;
  error?: string;
  onChange: (value: string) => void;
  /** Resolves to the error found, so the field can take the focus. */
  onSubmit: () => Promise<string | undefined>;
  busy: boolean;
  blocked: boolean;
  banner: ReactNode;
  next?: string;
};

/** The code tab of D-B2 (2226:28): the mobile number and "Send OTP". */
export function OtpRequestForm({
  mobile,
  error,
  onChange,
  onSubmit,
  busy,
  blocked,
  banner,
  next,
}: OtpRequestFormProps) {
  const input = useRef<HTMLInputElement>(null);
  const hintId = useId();

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (await onSubmit()) input.current?.focus();
  }

  return (
    <form noValidate onSubmit={handleSubmit} className="flex flex-col gap-5">
      <Input
        ref={input}
        label={text.mobile}
        type="tel"
        prefix="+91"
        autoComplete="tel-national"
        inputMode="numeric"
        maxLength={20}
        value={mobile}
        error={error}
        aria-describedby={hintId}
        onChange={(event) => onChange(event.target.value)}
      />
      <p id={hintId} className="text-label text-muted">
        {text.hint}
      </p>

      {banner}

      <Button
        type="submit"
        fullWidth
        loading={busy}
        loadingText={text.submitting}
        disabled={mobile.trim() === "" || blocked}
      >
        {text.submit}
      </Button>

      <p className="text-body-sm leading-tight text-muted">
        {loginText.newHere}{" "}
        <Link href={signUpHref(next)}>{loginText.createAccount}</Link>
      </p>
    </form>
  );
}
