import { formatRupees } from "@elite-cloak-room/config/money";
import { estimatePrice } from "@/app/(site)/pricing/_parts/estimate";
import type { BookingView, PriceLine } from "@/lib/api/booking-api";
import type { BookingText } from "@/content/booking";
import type { BookingPreview } from "./booking-flow-provider";
import type { BookingConfig } from "./config";
import { fill } from "./fill";
import { formatDayMonth, formatVisit, formatVisitDate, formatSlot } from "./format";

/*
 * What the "Your booking" card shows (C1–C4). Before the booking is priced, its amounts are an
 * ESTIMATE from the pricing page's estimate.ts, labelled as one. Once the API has priced it (status
 * AWAITING_PAYMENT and later, `priceLines` set), the card shows the API's lines and total only.
 */

export type SummaryRow = {
  id: "plan" | "items" | "add-ons" | "packing" | "pickup" | "storage";
  label: string;
  /** null: not chosen yet ("—"). */
  value: string | null;
  /** Shown on the right of the label, such as "₹559". */
  amount?: string;
};

export type BookingSummaryModel =
  | { source: "estimate"; rows: SummaryRow[]; totalPaise: number }
  | { source: "server"; rows: SummaryRow[]; lines: PriceLine[]; totalPaise: number };

function itemsText(config: BookingConfig): string {
  const text = config.items
    .filter((item) => item.includedInBasic > 0)
    .map(({ name, includedInBasic }) => {
      const word = name.toLowerCase();
      return includedInBasic === 1 ? word : `${includedInBasic} ${word}s`;
    })
    .join(", ");
  return text.charAt(0).toUpperCase() + text.slice(1);
}

function addOnsText(config: BookingConfig, addOns: Record<string, number>): string | null {
  const parts = config.items
    .filter((item) => (addOns[item.id] ?? 0) > 0)
    .map((item) => `${item.name} × ${addOns[item.id]}`);
  return parts.length > 0 ? parts.join(", ") : null;
}

function storageText(booking: BookingView, text: BookingText): string | null {
  const { pickup } = booking;
  if (!pickup) return null;
  const included = booking.includedUntil
    ? `${booking.storageDays} days (${formatDayMonth(pickup.date)} – ${formatDayMonth(booking.includedUntil)})`
    : `${booking.storageDays} days`;
  const visit = booking.return
    ? `${text.dropOff}: ${formatVisitDate(booking.return.date)} · ${formatSlot(booking.return.start, booking.return.end)}`
    : text.decideLater;
  const weeks =
    booking.extraWeeks > 0
      ? fill(booking.extraWeeks === 1 ? text.extraWeek : text.extraWeeks, {
          weeks: booking.extraWeeks,
        })
      : null;
  return [included, weeks, visit].filter(Boolean).join(" · ");
}

/** The booking's choices, with the step's unsaved ones over them. */
export function choicesOf(booking: BookingView, preview: BookingPreview | null) {
  return {
    addOns: preview?.addOns ?? booking.addOns,
    packing: preview?.packing ?? booking.packing,
    extraWeeks: preview?.extraWeeks ?? booking.extraWeeks,
  };
}

export function bookingSummary(
  booking: BookingView,
  preview: BookingPreview | null,
  config: BookingConfig,
  text: BookingText,
): BookingSummaryModel {
  const visitRows: SummaryRow[] = [
    {
      id: "pickup",
      label: text.summaryPickup,
      value: booking.pickup ? formatVisit(booking.pickup, config.locationName) : null,
    },
    { id: "storage", label: text.summaryStorage, value: storageText(booking, text) },
  ];

  if (booking.priceLines.length > 0 && booking.totalPaise !== null) {
    return {
      source: "server",
      rows: [
        { id: "plan", label: text.summaryPlan, value: text.summaryPlanLine },
        { id: "items", label: text.summaryItems, value: itemsText(config) },
        ...(addOnsText(config, booking.addOns)
          ? [{ id: "add-ons" as const, label: text.summaryAddOns, value: addOnsText(config, booking.addOns) }]
          : []),
        ...visitRows,
      ],
      lines: booking.priceLines,
      totalPaise: booking.totalPaise,
    };
  }

  const choices = choicesOf(booking, preview);
  const counts: Record<string, number> = {};
  for (const item of config.items) {
    counts[item.id] = item.includedInBasic + (choices.addOns[item.id] ?? 0);
  }
  const estimate = estimatePrice(config.calculatorRules, {
    counts,
    sameDay: false,
    extraWeeks: choices.extraWeeks,
    packing: choices.packing && config.packing.available,
  });
  const planPaise = estimate.plan === "basic" ? estimate.planPaise : config.calculatorRules.basicPricePaise;
  const extrasPaise =
    estimate.plan === "basic" ? estimate.extras.reduce((sum, extra) => sum + extra.paise, 0) : 0;
  const addOns = addOnsText(config, choices.addOns);

  const rows: SummaryRow[] = [
    {
      id: "plan",
      label: text.summaryPlan,
      value: text.summaryPlanLine,
      amount: formatRupees(planPaise),
    },
    { id: "items", label: text.summaryItems, value: itemsText(config) },
  ];
  if (addOns) {
    rows.push({
      id: "add-ons",
      label: text.summaryAddOns,
      value: addOns,
      amount: formatRupees(extrasPaise),
    });
  }
  if (estimate.plan !== null && estimate.packingPaise > 0) {
    rows.push({
      id: "packing",
      label: text.summaryPacking,
      value: text.summaryPacking,
      amount: formatRupees(estimate.packingPaise),
    });
  }
  rows.push(
    ...visitRows.map((row) =>
      row.id === "storage" && estimate.plan !== null && estimate.extraWeeksPaise > 0
        ? { ...row, amount: formatRupees(estimate.extraWeeksPaise) }
        : row,
    ),
  );

  return {
    source: "estimate",
    rows,
    totalPaise: estimate.plan === null ? planPaise : estimate.totalPaise,
  };
}
