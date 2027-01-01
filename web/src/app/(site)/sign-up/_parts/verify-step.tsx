"use client";

import { useRef, useState, type FormEvent } from "react";
import { formatMaskedPhone } from "@/components/layout/site-navbar";
import { Button } from "@/components/ui/button";
import { OtpInput } from "@/components/ui/otp-input";
import { Spinner } from "@/components/ui/spinner";
import { signUpText } from "@/content/sign-up";
import { formatCountdown, useCountdown } from "@/lib/use-countdown";
import { BackButton, LoginPrompt, NoticeBanner, StepHeader, type Notice } from "./parts";

const text = signUpText.verify;
const codeLength = 6;

export type VerifyStepProps = {
  /** Masked by the API: "+91********10". */
  codeSentTo: string;
  /** When "Resend" may be used (ms). */
  resendAt: number;
  /** The message when the API did not accept the code. */
  codeError?: string;
  onClearCodeError: () => void;
  /** Resolves to true when the code was accepted (the flow then shows step 3). */
  onVerify: (code: string) => Promise<boolean>;
  onResend: () => Promise<void>;
  onChangeNumber: () => void;
  busy: boolean;
  resending: boolean;
  blocked: boolean;
  notice: Notice | null;
  next?: string;
  focusOnShow: boolean;
};

/**
 * Step 2 (D-B1, 2219:28): the 6-digit code, "Resend" after the countdown, and "Change" to go back
 * to step 1. It offers the login too: step 1 never says that a number has an account.
 */
export function VerifyStep({
  codeSentTo,
  resendAt,
  codeError,
  onClearCodeError,
  onVerify,
  onResend,
  onChangeNumber,
  busy,
  resending,
  blocked,
  notice,
  next,
  focusOnShow,
}: VerifyStepProps) {
  const [code, setCode] = useState("");
  const [localError, setLocalError] = useState<string>();
  const input = useRef<HTMLInputElement>(null);
  const form = useRef<HTMLFormElement>(null);
  const resendIn = useCountdown(resendAt);
  const error = localError ?? codeError;

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (code.length !== codeLength) {
      setLocalError(signUpText.errors.codeIncomplete);
      input.current?.focus();
      return;
    }
    const accepted = await onVerify(code);
    if (!accepted) input.current?.focus();
  }

  async function handleResend() {
    await onResend();
    setCode("");
    input.current?.focus();
  }

  return (
    <form ref={form} noValidate onSubmit={handleSubmit} className="flex flex-col gap-5">
      <StepHeader step={2} title={text.title} focusOnShow={focusOnShow}>
        <p>
          {text.sentTo} {/* The number and "Change" stay on one line. */}
          <span className="whitespace-nowrap">
            <strong className="font-bold text-ink">{formatMaskedPhone(codeSentTo)}</strong>{" "}
            <button
              type="button"
              onClick={onChangeNumber}
              aria-label={text.changeLabel}
              className="ml-1 cursor-pointer rounded-xs font-bold text-coral underline-offset-4 hover:underline"
            >
              {text.change}
            </button>
          </span>
        </p>
      </StepHeader>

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

      <NoticeBanner notice={notice} next={next} onRetry={() => form.current?.requestSubmit()} />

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
            <span aria-hidden="true">{text.resendIn(formatCountdown(resendIn))}</span>
            <span className="sr-only">{text.resendIn(`${resendIn} seconds`)}</span>
          </span>
        ) : (
          <button
            type="button"
            onClick={() => void handleResend()}
            disabled={resending || busy || blocked}
            aria-busy={resending || undefined}
            className="inline-flex cursor-pointer items-center gap-1.5 rounded-xs font-bold text-coral underline-offset-4 not-disabled:hover:underline disabled:cursor-not-allowed disabled:text-faint"
          >
            {resending && <Spinner className="size-4" />}
            {resending ? text.resending : text.resend}
          </button>
        )}
      </p>

      <LoginPrompt next={next} />

      <BackButton onClick={onChangeNumber} disabled={busy} />
    </form>
  );
}
