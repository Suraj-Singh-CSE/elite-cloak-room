"use client";

import { useRef, useState, type FormEvent, type ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { OtpInput } from "@/components/ui/otp-input";
import { Spinner } from "@/components/ui/spinner";
import { formatCountdown, useCountdown } from "@/lib/use-countdown";
import { BackButton, StepHeading } from "./form-parts";

const codeLength = 6;

export type CodeFormText = {
  title: string;
  code: string;
  submit: string;
  submitting: string;
  didntGetCode: string;
  resendIn: (time: string) => string;
  resend: string;
  resending: string;
  back: string;
  codeIncomplete: string;
};

export type CodeFormProps = {
  text: CodeFormText;
  /** The line under the heading: where the code was sent. */
  description: ReactNode;
  /** When "Resend" may be used (ms, as Date.now() counts). */
  resendAt: number;
  /** The message when the API did not accept the code. */
  codeError?: string;
  onClearCodeError: () => void;
  /** Resolves to true when the code was accepted (the screen then moves on). */
  onVerify: (code: string) => Promise<boolean>;
  onResend: () => Promise<void>;
  onBack: () => void;
  busy: boolean;
  resending: boolean;
  /** A 429 is counting down: the button is disabled. */
  blocked: boolean;
  /** The banner above the button, if any. */
  banner?: ReactNode;
  focusOnShow: boolean;
};

/**
 * "Enter the code" of the login with a code (D-B2, 2226:144) and of "Forgot password" (D-B4 step 2,
 * 2221:404): the 6 boxes, the button, "Resend" after the countdown, and "← Back".
 */
export function CodeForm({
  text,
  description,
  resendAt,
  codeError,
  onClearCodeError,
  onVerify,
  onResend,
  onBack,
  busy,
  resending,
  blocked,
  banner,
  focusOnShow,
}: CodeFormProps) {
  const [code, setCode] = useState("");
  const [localError, setLocalError] = useState<string>();
  const input = useRef<HTMLInputElement>(null);
  const resendIn = useCountdown(resendAt);
  const error = localError ?? codeError;

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (code.length !== codeLength) {
      setLocalError(text.codeIncomplete);
      input.current?.focus();
      return;
    }
    // A refused code stays in the boxes, drawn in red (D-B5, 5), until it is changed.
    const accepted = await onVerify(code);
    if (!accepted) input.current?.focus();
  }

  async function handleResend() {
    await onResend();
    setCode("");
    input.current?.focus();
  }

  return (
    <form noValidate onSubmit={handleSubmit} className="flex flex-col gap-5">
      <StepHeading title={text.title} focusOnShow={focusOnShow}>
        {description}
      </StepHeading>

      <OtpInput
        ref={input}
        label={text.code}
        value={code}
        onChange={(digits) => {
          setCode(digits);
          setLocalError(undefined);
          if (codeError) onClearCodeError();
        }}
        error={error}
      />

      {banner}

      <Button
        type="submit"
        fullWidth
        loading={busy}
        loadingText={text.submitting}
        // Enabled with a partial code, as in Figma; submitting one says what is missing.
        disabled={blocked || resending}
      >
        {text.submit}
      </Button>

      <p className="flex flex-wrap items-center gap-x-1 text-body-sm leading-tight text-muted">
        {text.didntGetCode}{" "}
        {resendIn > 0 ? (
          <span className="font-bold text-navy">
            {/* Read once, not every second: the live region is the button that appears at 0. */}
            <span aria-hidden="true">
              {text.resendIn(formatCountdown(resendIn))}
            </span>
            <span className="sr-only">
              {text.resendIn(`${resendIn} seconds`)}
            </span>
          </span>
        ) : (
          <button
            type="button"
            onClick={() => void handleResend()}
            disabled={resending || busy}
            aria-busy={resending || undefined}
            className="inline-flex cursor-pointer items-center gap-1.5 rounded-xs font-bold text-coral underline-offset-4 not-disabled:hover:underline disabled:cursor-not-allowed disabled:text-faint"
          >
            {resending && <Spinner className="size-4" />}
            {resending ? text.resending : text.resend}
          </button>
        )}
      </p>

      <BackButton onClick={onBack} disabled={busy}>
        {text.back}
      </BackButton>
    </form>
  );
}
