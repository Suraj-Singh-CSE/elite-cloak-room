"use client";

import { useEffect, useRef, type ReactNode } from "react";
import NextLink from "next/link";
import { ArrowLeft } from "lucide-react";
import { StepProgress } from "@/components/auth/step-progress";
import { Banner } from "@/components/ui/banner";
import { Link } from "@/components/ui/link";
import { messageForError } from "@/content/auth-errors";
import { signUpText } from "@/content/sign-up";
import { ApiError } from "@/lib/api/api-error";
import { prefetchFor } from "@/lib/routes";
import { loginLink } from "@/lib/safe-next-path";
import { useCountdown } from "@/lib/use-countdown";

/** A message above the button of a step. */
export type Notice =
  /** Any refused call, with the text of messageForError. `retryable` adds "Try again". */
  | { type: "error"; error: unknown; retryable?: boolean }
  /** A 429: the text counts down to `until` (ms) and the banner goes away at 0. */
  | { type: "wait"; error: ApiError; until: number }
  /** The number of a verified owner already has an account: offer the login. */
  | { type: "phone-not-available" }
  | { type: "info"; message: string };

/** Progress, the step's heading and the line under it. The heading takes the focus when shown. */
export function StepHeader({
  step,
  title,
  focusOnShow,
  children,
}: {
  step: 1 | 2 | 3;
  title: string;
  /** False on the first render of the page, so the focus stays where the browser put it. */
  focusOnShow: boolean;
  children: ReactNode;
}) {
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    if (focusOnShow) heading.current?.focus();
  }, [focusOnShow]);

  return (
    <>
      <StepProgress step={step} of={3} label={signUpText.progress(step, 3)} />
      <div className="flex flex-col gap-2">
        <h1
          ref={heading}
          tabIndex={-1}
          className="text-heading leading-tight font-bold text-ink outline-none"
        >
          {title}
        </h1>
        <div className="text-body-md text-muted">{children}</div>
      </div>
    </>
  );
}

/** "Already have an account? Login", keeping `next`. */
export function LoginPrompt({ next }: { next?: string }) {
  return (
    <p className="text-body-sm leading-tight text-muted">
      {signUpText.alreadyHaveAccount} <Link href={loginLink(next)}>{signUpText.login}</Link>
    </p>
  );
}

/** "← Back" under the button of steps 2 and 3. */
export function BackButton({ onClick, disabled }: { onClick: () => void; disabled?: boolean }) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      className="flex w-fit cursor-pointer items-center gap-1 rounded-xs text-body-sm leading-tight font-bold text-muted hover:text-navy disabled:cursor-not-allowed"
    >
      <ArrowLeft aria-hidden="true" size={14} strokeWidth={2.5} />
      {signUpText.back}
    </button>
  );
}

function WaitBanner({ error, until }: { error: ApiError; until: number }) {
  const seconds = useCountdown(until);
  if (seconds <= 0) return null;
  // The same text as messageForError, with the wait counted down.
  const waiting = new ApiError({
    status: error.status,
    reason: error.reason,
    detail: error.detail,
    retryAfter: seconds,
  });
  return <Banner>{messageForError(waiting)}</Banner>;
}

/** The banner of a Notice. Texts come from content/auth-errors.ts, never from the API. */
export function NoticeBanner({
  notice,
  next,
  onRetry,
}: {
  notice: Notice | null;
  next?: string;
  /** What "Try again" does: the step sends its form again. */
  onRetry?: () => void;
}) {
  if (!notice) return null;
  switch (notice.type) {
    case "wait":
      return <WaitBanner error={notice.error} until={notice.until} />;
    case "phone-not-available":
      return (
        <Banner>
          {messageForError(
            new ApiError({ status: 409, reason: "phone-not-available", detail: "" }),
          )}{" "}
          {/* The banner's colour: coral on pink would be too faint to read. */}
          <NextLink
            href={loginLink(next)}
            prefetch={prefetchFor(loginLink(next))}
            className="rounded-xs font-bold underline underline-offset-4"
          >
            {signUpText.login}
          </NextLink>
        </Banner>
      );
    case "info":
      return <Banner tone="info">{notice.message}</Banner>;
    case "error":
      return (
        <Banner>
          {messageForError(notice.error)}
          {notice.retryable && onRetry && (
            <>
              {" "}
              <button
                type="button"
                onClick={onRetry}
                className="cursor-pointer rounded-xs font-bold underline underline-offset-4"
              >
                {signUpText.errors.retry}
              </button>
            </>
          )}
        </Banner>
      );
  }
}
