"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import NextLink from "next/link";
import { useRouter } from "next/navigation";
import { Button } from "@/components/ui/button";
import { messageForError } from "@/content/auth-errors";
import { ApiError, isApiError, networkError } from "@/lib/api/api-error";
import {
  cancelBooking,
  createBooking,
  listBookings,
  type BookingSummary,
  type BookingView,
  type DraftStep,
} from "@/lib/api/booking-api";
import type { BookingText } from "@/content/booking";
import { useBookingSetup } from "./config-context";
import { fill } from "./fill";
import { BookingSkeleton, StateCard } from "./states";
import { FlowBody } from "./step-layout";
import { bookingPath } from "./steps";

type EntryState =
  | { kind: "starting" }
  | { kind: "resume"; booking: BookingView }
  | { kind: "too-many-drafts"; open: BookingSummary[] | null }
  | { kind: "failed"; error: ApiError };

/** Whether a resumed draft has anything worth asking about; an untouched one just opens. */
export function hasProgress(booking: BookingView): boolean {
  return (
    (booking.draftStep ?? 1) > 1 ||
    Object.keys(booking.addOns).length > 0 ||
    booking.packing ||
    Boolean(booking.customerNote) ||
    booking.pickup !== null
  );
}

function savedAgo(updatedAt: string, text: BookingText, now = Date.now()): string {
  const minutes = Math.max(0, Math.floor((now - Date.parse(updatedAt)) / 60_000));
  if (!Number.isFinite(minutes) || minutes < 1) return text.savedJustNow;
  if (minutes < 60) return fill(text.savedMinutes, { count: minutes });
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return hours === 1 ? text.savedHour : fill(text.savedHours, { count: hours });
  const days = Math.floor(hours / 24);
  return days === 1 ? text.savedDay : fill(text.savedDays, { count: days });
}

/**
 * /book: resumes the newest open draft or makes one (`POST /api/v1/bookings` with `resumeDraft`),
 * then opens it at /book/<id>/<step>. A resumed draft with progress gets C9's "You have an unfinished
 * booking" first, with "Continue" and "Start over" (cancels it and makes a new one).
 */
export function BookingEntry() {
  const router = useRouter();
  const { config, text } = useBookingSetup();
  const [state, setState] = useState<EntryState>({ kind: "starting" });
  const [busy, setBusy] = useState(false);
  const started = useRef(false);

  const open = useCallback(
    (booking: BookingView) => {
      router.replace(bookingPath(booking.id, (booking.draftStep ?? 1) as DraftStep));
    },
    [router],
  );

  const failed = useCallback(async (error: unknown) => {
    const apiError = isApiError(error) ? error : networkError();
    if (apiError.reason === "too-many-drafts") {
      setState({ kind: "too-many-drafts", open: null });
      try {
        const page = await listBookings({ limit: 20 });
        const open = page.bookings.filter(
          (booking) => booking.status === "DRAFT" || booking.status === "AWAITING_PAYMENT",
        );
        setState({ kind: "too-many-drafts", open });
      } catch {
        // The message alone still explains what to do.
      }
      return;
    }
    setState({ kind: "failed", error: apiError });
  }, []);

  const start = useCallback(async () => {
    setState({ kind: "starting" });
    try {
      const { booking, resumed } = await createBooking({
        plan: "BASIC",
        locationId: config.locationId,
        resumeDraft: true,
      });
      if (resumed && hasProgress(booking)) setState({ kind: "resume", booking });
      else open(booking);
    } catch (error) {
      await failed(error);
    }
  }, [config.locationId, failed, open]);

  useEffect(() => {
    // Once per visit, also under React's double effects in development.
    if (started.current) return;
    started.current = true;
    void start();
  }, [start]);

  async function startOver(booking: BookingView) {
    setBusy(true);
    try {
      await cancelBooking(booking.id, booking.version);
      const created = await createBooking({ plan: "BASIC", locationId: config.locationId });
      open(created.booking);
    } catch (error) {
      await failed(error);
    } finally {
      setBusy(false);
    }
  }

  if (state.kind === "starting") return <BookingSkeleton label={text.startingBooking} />;

  if (state.kind === "resume") {
    const { booking } = state;
    const step = (booking.draftStep ?? 1) as DraftStep;
    return (
      <FlowBody centered>
        <StateCard
          icon="clock"
          title={text.resumeTitle}
          actions={
            <>
              <Button size="md" className="min-h-12.5 text-body-md" onClick={() => open(booking)}>
                {text.resumeContinue}
              </Button>
              <button
                type="button"
                disabled={busy}
                aria-busy={busy || undefined}
                onClick={() => void startOver(booking)}
                className="cursor-pointer rounded-xs text-label leading-tight font-bold text-muted hover:underline disabled:cursor-wait"
              >
                {text.startOver}
              </button>
            </>
          }
        >
          {fill(text.resumeText, {
            plan: text.plans.basic.name,
            step: text.steps[step],
            saved: savedAgo(booking.updatedAt, text),
          })}
        </StateCard>
      </FlowBody>
    );
  }

  if (state.kind === "too-many-drafts") {
    return (
      <FlowBody centered>
        <StateCard icon="circle-alert" title={text.tooManyDraftsTitle}>
          <p>{text.tooManyDraftsText}</p>
        </StateCard>
        {state.open && state.open.length > 0 && (
          <section aria-labelledby="open-bookings" className="flex w-full flex-col gap-3">
            <h2 id="open-bookings" className="text-lead leading-tight font-bold text-ink">
              {text.openBookingsTitle}
            </h2>
            <ul className="flex w-full flex-col gap-2">
              {state.open.map((booking) => (
                <li
                  key={booking.id}
                  className="flex items-center justify-between gap-4 rounded-xl border border-line bg-white px-5 py-3"
                >
                  <span className="text-body-sm font-bold text-navy">
                    {booking.reference}
                    <span className="ml-2 font-medium text-muted">
                      {text.steps[booking.status === "DRAFT" ? (booking.draftStep ?? 1) : 5]}
                    </span>
                  </span>
                  <NextLink
                    href={bookingPath(booking.id)}
                    prefetch={false}
                    className="text-body-sm font-bold text-coral hover:underline"
                  >
                    {text.openBooking}
                  </NextLink>
                </li>
              ))}
            </ul>
          </section>
        )}
      </FlowBody>
    );
  }

  return (
    <FlowBody centered>
      <StateCard
        icon="circle-alert"
        tone="error"
        title={state.error.isNetworkError ? text.networkTitle : text.errorTitle}
        actions={
          <Button size="md" onClick={() => void start()}>
            {text.tryAgain}
          </Button>
        }
      >
        <p role="alert">{messageForError(state.error)}</p>
      </StateCard>
    </FlowBody>
  );
}
