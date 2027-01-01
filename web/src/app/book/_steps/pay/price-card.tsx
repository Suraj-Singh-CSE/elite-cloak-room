"use client";

import { useEffect, useState } from "react";
import { formatRupees } from "@elite-cloak-room/config/money";
import { Banner } from "@/components/ui/banner";
import { Button } from "@/components/ui/button";
import { Icon } from "@/components/ui/icon";
import { messageForError } from "@/content/auth-errors";
import type { PriceLine } from "@/lib/api/booking-api";
import { cn } from "@/lib/cn";
import { useBookingFlow } from "../../_flow/booking-flow-provider";
import { useBookingSetup } from "../../_flow/config-context";
import { fill } from "../../_flow/fill";
import { usePay } from "./pay-context";

/** The time now, once a second while `active`. */
function useNow(active: boolean): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!active) return;
    const tick = () => setNow(Date.now());
    const first = setTimeout(tick, 0);
    const timer = setInterval(tick, 1000);
    return () => {
      clearTimeout(first);
      clearInterval(timer);
    };
  }, [active]);
  return now;
}

/** "29:41". */
function clock(ms: number): string {
  const seconds = Math.max(0, Math.ceil(ms / 1000));
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

/** An amount as the API gave it: a free visit says "Free", a discount (negative) has a minus. */
function LineAmount({ line }: { line: PriceLine }) {
  const { text } = useBookingSetup();
  if (line.kind === "VISITS" && line.amountPaise === 0) {
    return <span className="text-success">{text.pay.free}</span>;
  }
  if (line.amountPaise < 0) {
    return <span className="text-success">−{formatRupees(-line.amountPaise)}</span>;
  }
  return <span className="text-ink">{formatRupees(line.amountPaise)}</span>;
}

function SecureNote({ className }: { className?: string }) {
  const { text } = useBookingSetup();
  return (
    <p
      className={cn(
        "flex items-center gap-2 text-caption leading-tight font-medium text-success",
        className,
      )}
    >
      <Icon name="lock" size={16} />
      {text.pay.secureNote}
    </p>
  );
}

/**
 * C5's card on the right, "Price details": the API's price lines and total only (no sums in the
 * browser), how long the price is held, and Pay. Replaces "Your booking" on step 5.
 */
export function PayAside() {
  const { text } = useBookingSetup();
  const { booking } = useBookingFlow();
  const { quote, requote, phase, error, pay } = usePay();
  const priced =
    booking.status === "AWAITING_PAYMENT" &&
    booking.priceLines.length > 0 &&
    booking.totalPaise !== null;
  const expiresAt = booking.quoteExpiresAt ? Date.parse(booking.quoteExpiresAt) : Number.NaN;
  const now = useNow(priced && Number.isFinite(expiresAt));
  const left = expiresAt - now;
  const expired =
    priced &&
    ((Number.isFinite(expiresAt) && left <= 0) ||
      (typeof error === "object" && error?.reason === "quote-expired"));
  const paying =
    phase.kind === "starting" || phase.kind === "checkout" || phase.kind === "confirming";

  return (
    <section
      aria-labelledby="price-details-title"
      className="flex w-full flex-col items-start gap-3.5 rounded-2xl bg-white p-6 shadow-card"
    >
      <h2 id="price-details-title" className="text-lead leading-tight font-bold text-ink">
        {text.pay.priceTitle}
      </h2>

      {!priced ? (
        <div className="flex w-full flex-col gap-3" aria-busy={quote.kind === "quoting"}>
          {quote.kind === "failed" ? (
            <p className="text-body-sm text-muted">{text.pay.notPricedTitle}</p>
          ) : (
            <>
              <p role="status" className="flex items-center gap-2 text-body-sm text-muted">
                <Icon name="clock" size={16} />
                {text.pay.pricing}
              </p>
              <span
                aria-hidden="true"
                className="block h-4 w-full rounded-md bg-line/60 motion-safe:animate-pulse"
              />
              <span
                aria-hidden="true"
                className="block h-4 w-2/3 rounded-md bg-line/60 motion-safe:animate-pulse"
              />
            </>
          )}
        </div>
      ) : (
        <>
          <dl className="flex w-full flex-col gap-3.5">
            {booking.priceLines.map((line, index) => (
              <div
                key={`${line.kind}-${index}`}
                className="flex w-full items-start justify-between gap-4 text-body-sm leading-tight"
              >
                <dt className="font-medium text-muted">{line.label}</dt>
                <dd className="shrink-0 font-bold">
                  <LineAmount line={line} />
                </dd>
              </div>
            ))}
          </dl>
          <hr className="w-full border-line" />
          <div className="flex w-full items-center justify-between gap-4 leading-tight text-ink">
            <span className="text-body font-bold">{text.pay.total}</span>
            <span className="text-heading-sm leading-tight font-black">
              {formatRupees(booking.totalPaise ?? 0)}
            </span>
          </div>
        </>
      )}

      {phase.kind === "unavailable" ? (
        <>
          <Button variant="accent" fullWidth disabled>
            {fill(text.pay.pay, { amount: formatRupees(booking.totalPaise ?? 0) })}
          </Button>
          <div
            role="status"
            className="flex w-full gap-3 rounded-lg bg-lavender-soft px-4 py-3 text-navy"
          >
            <Icon name="clock" size={18} className="mt-0.5 shrink-0" />
            <div className="flex flex-col gap-1">
              <p className="text-body-sm leading-tight font-bold">{text.pay.unavailableTitle}</p>
              <p className="text-label">{text.pay.unavailableText}</p>
            </div>
          </div>
        </>
      ) : expired ? (
        <div className="flex w-full flex-col gap-3">
          <div
            role="alert"
            className="flex w-full flex-col gap-1 rounded-lg bg-warning-soft px-4 py-3"
          >
            <p className="text-body-sm leading-tight font-bold text-ink">{text.pay.expiredTitle}</p>
            <p className="text-label text-muted">{text.pay.expiredText}</p>
          </div>
          <Button fullWidth loading={quote.kind === "quoting"} onClick={() => void requote()}>
            {text.pay.updatePrice}
          </Button>
        </div>
      ) : priced ? (
        <>
          <Button
            variant="accent"
            fullWidth
            loading={paying}
            loadingText={phase.kind === "confirming" ? undefined : text.pay.opening}
            onClick={() => void pay()}
          >
            {fill(text.pay.pay, { amount: formatRupees(booking.totalPaise ?? 0) })}
          </Button>
          {Number.isFinite(expiresAt) && (
            <p className="flex items-center gap-2 text-caption leading-tight font-medium text-muted">
              <Icon name="clock" size={16} />
              <span aria-hidden="true">{fill(text.pay.heldFor, { time: clock(left) })}</span>
              <span className="sr-only">
                {fill(text.pay.heldForLabel, { minutes: Math.max(1, Math.ceil(left / 60_000)) })}
              </span>
            </p>
          )}
        </>
      ) : null}

      {error && !expired && phase.kind !== "unavailable" && (
        <Banner>
          {error === "checkout-not-loaded"
            ? text.pay.checkoutNotLoaded
            : error === "not-payable"
              ? text.pay.notPayable
              : messageForError(error)}
        </Banner>
      )}

      <SecureNote />
    </section>
  );
}
