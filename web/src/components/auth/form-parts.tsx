"use client";

import { useEffect, useRef, type ReactNode } from "react";
import { ArrowLeft } from "lucide-react";
import { Banner } from "@/components/ui/banner";
import { messageForError } from "@/content/auth-errors";
import { ApiError, isApiError } from "@/lib/api/api-error";
import { useCountdown } from "@/lib/use-countdown";

/*
 * Parts shared by the account screens: sign-up (D-B1), login (D-B2) and "Forgot password" (D-B4).
 */

/** A message above the button of a form. Texts come from content/, never from the API. */
export type FormNotice =
  /** Any refused call, with the text of messageForError. `retryable` adds "Try again". */
  | { type: "error"; error: unknown; retryable?: boolean }
  /** A 429: the text counts down to `until` (ms) and the banner goes away at 0. */
  | { type: "wait"; error: ApiError; until: number }
  | { type: "info"; message: string };

/** `seconds` from now, in ms, as Date.now() counts. */
export function secondsFromNow(seconds: number): number {
  return Date.now() + seconds * 1000;
}

/**
 * The notice for a refused call: a countdown for a 429 with `retryAfter`, "Try again" when the API
 * could not be reached (pass `retryable` false where another button already tries again).
 */
export function noticeForError(error: unknown, retryable = true): FormNotice {
  if (isApiError(error)) {
    if (error.status === 429 && error.retryAfter !== undefined) {
      return { type: "wait", error, until: secondsFromNow(error.retryAfter) };
    }
    if (error.isNetworkError) return { type: "error", error, retryable };
  }
  return { type: "error", error };
}

/**
 * The banner of a 429, with the same text as messageForError and the wait counted down. It goes
 * away at 0. `children` come after the text, such as a button to log in with a code instead.
 */
export function WaitBanner({
  error,
  until,
  children,
}: {
  error: ApiError;
  until: number;
  children?: ReactNode;
}) {
  const seconds = useCountdown(until);
  if (seconds <= 0) return null;
  const waiting = new ApiError({
    status: error.status,
    reason: error.reason,
    detail: error.detail,
    retryAfter: seconds,
  });
  return (
    <Banner>
      {messageForError(waiting)}
      {children}
    </Banner>
  );
}

/** A bold button inside a banner, in the banner's colour (coral on pink would be too faint). */
export function BannerButton({
  onClick,
  children,
}: {
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <>
      {" "}
      <button
        type="button"
        onClick={onClick}
        className="cursor-pointer rounded-xs font-bold underline underline-offset-4"
      >
        {children}
      </button>
    </>
  );
}

/** The banner of a FormNotice. */
export function FormNoticeBanner({
  notice,
  onRetry,
  retryLabel,
}: {
  notice: FormNotice | null;
  /** What "Try again" does: the form is sent again. */
  onRetry?: () => void;
  retryLabel: string;
}) {
  if (!notice) return null;
  switch (notice.type) {
    case "wait":
      return <WaitBanner error={notice.error} until={notice.until} />;
    case "info":
      return <Banner tone="info">{notice.message}</Banner>;
    case "error":
      return (
        <Banner>
          {messageForError(notice.error)}
          {notice.retryable && onRetry && (
            <BannerButton onClick={onRetry}>{retryLabel}</BannerButton>
          )}
        </Banner>
      );
  }
}

/** "← Back" under the button of a step. */
export function BackButton({
  onClick,
  disabled,
  children,
}: {
  onClick: () => void;
  disabled?: boolean;
  children: ReactNode;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      className="flex w-fit cursor-pointer items-center gap-1 rounded-xs text-body-sm leading-tight font-bold text-muted hover:text-navy disabled:cursor-not-allowed"
    >
      <ArrowLeft aria-hidden="true" size={14} strokeWidth={2.5} />
      {children}
    </button>
  );
}

/**
 * The `<h1>` of a step and the text under it. The heading takes the focus when the step is shown
 * after another one, so screen readers announce the new step.
 */
export function StepHeading({
  title,
  focusOnShow,
  children,
}: {
  title: string;
  /** False on the first render of the page, so the focus stays where the browser put it. */
  focusOnShow: boolean;
  children?: ReactNode;
}) {
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    if (focusOnShow) heading.current?.focus();
  }, [focusOnShow]);

  return (
    <div className="flex flex-col gap-2">
      <h1
        ref={heading}
        tabIndex={-1}
        className="text-heading leading-tight font-bold text-ink outline-none"
      >
        {title}
      </h1>
      {children && <div className="text-body-md text-muted">{children}</div>}
    </div>
  );
}
