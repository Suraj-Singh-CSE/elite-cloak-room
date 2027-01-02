"use client";

import type { ReactNode } from "react";
import { Button, ButtonLink } from "@/components/ui/button";
import { Icon, type IconName } from "@/components/ui/icon";
import { messageForError } from "@/content/auth-errors";
import type { ApiError } from "@/lib/api/api-error";
import { cn } from "@/lib/cn";
import { routes } from "@/lib/routes";
import { useBookingSetup } from "./config-context";
import { FlowBody } from "./step-layout";

/*
 * The states of C9 that every step shares: loading, a booking that cannot be loaded, and the card
 * that explains a state. Step-specific states (a full slot, a failed payment) belong to their steps.
 */

function Block({ className }: { className: string }) {
  return <span aria-hidden="true" className={cn("block rounded-md bg-line/60", className)} />;
}

/** The shape of a step while the booking loads, with its text for screen readers. */
export function BookingSkeleton({ label }: { label?: string }) {
  const { text } = useBookingSetup();

  return (
    <div role="status" aria-live="polite" aria-busy="true">
      <span className="sr-only">{label ?? text.loading}</span>
      <FlowBody
        aside={
          <div className="flex flex-col gap-4 rounded-2xl bg-white p-6 shadow-card motion-safe:animate-pulse">
            <Block className="h-5 w-32" />
            <Block className="h-9 w-full" />
            <Block className="h-9 w-full" />
            <Block className="h-9 w-2/3" />
            <Block className="h-13 w-full" />
          </div>
        }
      >
        <div className="flex w-full flex-col gap-6 motion-safe:animate-pulse">
          <div className="flex flex-col gap-3">
            <Block className="h-4 w-20" />
            <Block className="h-9 w-72 max-w-full" />
            <Block className="h-5 w-full max-w-130" />
          </div>
          <Block className="h-36 w-full rounded-2xl bg-white" />
          <Block className="h-28 w-full rounded-2xl bg-white" />
          <Block className="h-28 w-full rounded-2xl bg-white" />
        </div>
      </FlowBody>
    </div>
  );
}

/**
 * A white card with an icon, a title, a text and buttons, for a state instead of a step, such as
 * "You have too many unfinished bookings". Laid out like C9's "Booking saved" card.
 */
export function StateCard({
  icon,
  tone = "lavender",
  title,
  children,
  actions,
  headingLevel = "h1",
}: {
  icon: IconName;
  tone?: "lavender" | "error" | "success";
  title: string;
  children?: ReactNode;
  actions?: ReactNode;
  headingLevel?: "h1" | "h2";
}) {
  const Heading = headingLevel;
  return (
    <section className="flex w-full flex-col gap-4 rounded-option bg-white px-6 py-5 shadow-raised sm:flex-row sm:items-center">
      <span
        className={cn(
          "flex size-12 shrink-0 items-center justify-center rounded-full",
          tone === "lavender" && "bg-lavender-soft text-navy",
          tone === "error" && "bg-error-soft text-error-strong",
          tone === "success" && "bg-success-soft text-success-strong",
        )}
      >
        <Icon name={icon} size={22} />
      </span>
      <div className="flex min-w-0 flex-1 flex-col gap-1">
        <Heading className="text-body leading-tight font-bold text-ink">{title}</Heading>
        {children && <div className="text-label text-muted">{children}</div>}
      </div>
      {actions && (
        <div className="flex shrink-0 flex-col items-stretch gap-1.5 sm:items-center">{actions}</div>
      )}
    </section>
  );
}

/** A booking that could not be loaded: not found (404), no network, or another error. */
export function BookingLoadError({ error, onRetry }: { error: ApiError; onRetry: () => void }) {
  const { text } = useBookingSetup();

  if (error.status === 404) {
    return (
      <FlowBody centered>
        <StateCard
          icon="search"
          title={text.notFoundTitle}
          actions={
            <ButtonLink href={routes.book} size="md">
              {text.startNewBooking}
            </ButtonLink>
          }
        >
          {text.notFoundText}
        </StateCard>
      </FlowBody>
    );
  }

  return (
    <FlowBody centered>
      <StateCard
        icon="circle-alert"
        tone="error"
        title={error.isNetworkError ? text.networkTitle : text.errorTitle}
        actions={
          <Button size="md" onClick={onRetry}>
            {text.tryAgain}
          </Button>
        }
      >
        <p role="alert">{messageForError(error)}</p>
      </StateCard>
    </FlowBody>
  );
}
