"use client";

import type { ReactNode } from "react";
import { formatRupees } from "@elite-cloak-room/config/money";
import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";
import { useBookingFlow } from "./booking-flow-provider";
import { useBookingSetup } from "./config-context";
import { bookingSummary, type BookingSummaryModel } from "./summary";

function Row({ label, amount, children, muted }: {
  label: string;
  amount?: string;
  muted?: boolean;
  children: ReactNode;
}) {
  return (
    <div className="flex w-full flex-col gap-1">
      <dt className="flex items-start justify-between gap-4">
        <span className="text-label leading-tight font-medium text-muted">{label}</span>
        {amount && <span className="text-body-sm leading-tight font-bold text-ink">{amount}</span>}
      </dt>
      <dd className={cn("text-body-sm font-bold", muted ? "text-disabled" : "text-navy")}>
        {children}
      </dd>
    </div>
  );
}

/** The rows, lines and total of a summary, for the card below and for views that show one read-only. */
export function SummaryContent({ model }: { model: BookingSummaryModel }) {
  const { text } = useBookingSetup();

  return (
    <>
      <dl className="flex w-full flex-col gap-3.5">
        {model.rows.map((row) => (
          <Row
            key={row.id}
            label={row.label}
            amount={model.source === "estimate" ? row.amount : undefined}
            muted={row.value === null}
          >
            {row.value ?? (
              <>
                <span aria-hidden="true">{text.summaryEmpty}</span>
                <span className="sr-only">{text.summaryNotSet}</span>
              </>
            )}
          </Row>
        ))}
      </dl>

      {model.source === "server" && (
        <>
          <hr className="w-full border-line" />
          <h3 className="text-body-md leading-tight font-bold text-ink">{text.priceTitle}</h3>
          <dl className="flex w-full flex-col gap-2.5">
            {model.lines.map((line, index) => (
              <div
                key={`${line.kind}-${index}`}
                className="flex items-start justify-between gap-4 text-label leading-tight"
              >
                <dt className="text-muted">{line.label}</dt>
                <dd
                  className={cn(
                    "shrink-0 font-bold",
                    line.kind === "VISITS" && line.amountPaise === 0 ? "text-success" : "text-ink",
                  )}
                >
                  {line.kind === "VISITS" && line.amountPaise === 0
                    ? text.free
                    : formatRupees(line.amountPaise)}
                </dd>
              </div>
            ))}
          </dl>
        </>
      )}

      <hr className="w-full border-line" />
      <div className="flex w-full flex-col gap-1">
        <div className="flex w-full items-center justify-between gap-4 leading-tight text-ink">
          <span className="text-body font-bold">
            {model.source === "estimate" ? text.estimatedTotal : text.total}
          </span>
          <span aria-live="polite" className="text-heading-sm leading-tight font-black">
            {formatRupees(model.totalPaise)}
          </span>
        </div>
        {model.source === "estimate" && (
          <p className="text-caption text-muted">{text.estimateNote}</p>
        )}
      </div>
    </>
  );
}

/**
 * "Your booking" (C1–C4): plan, items, add-ons, pick-up, storage and the total, then the step's
 * action (Continue) and "Free pick-up & drop-off". The amounts are the estimate until the API has
 * priced the booking; after that the API's price lines only.
 */
export function BookingSummary({ action, footer }: { action?: ReactNode; footer?: ReactNode }) {
  const { config, text } = useBookingSetup();
  const { booking, preview } = useBookingFlow();
  const model = bookingSummary(booking, preview, config, text);

  return (
    <SummaryCard title={text.summaryTitle}>
      <SummaryContent model={model} />
      {action}
      {footer ?? (
        <p className="flex items-center gap-2 text-caption leading-tight font-medium text-success">
          <span className="flex size-4.5 shrink-0 items-center justify-center rounded-full bg-success-soft">
            <Icon name="check" size={12} />
          </span>
          {text.freeVisits}
        </p>
      )}
    </SummaryCard>
  );
}

export function SummaryCard({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section
      aria-label={title}
      className="flex w-full flex-col items-start gap-3.5 rounded-2xl bg-white p-6 shadow-card"
    >
      <h2 className="text-lead leading-tight font-bold text-ink">{title}</h2>
      {children}
    </section>
  );
}
