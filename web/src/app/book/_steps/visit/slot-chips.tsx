"use client";

import type { Availability, AvailabilityDate } from "@/lib/api/booking-api";
import { cn } from "@/lib/cn";
import { useBookingSetup } from "../../_flow/config-context";
import { formatSlot } from "../../_flow/format";
import { isBookable } from "./calendar";

/**
 * The time slots of the chosen date (C3 "Time slot", C9 "Slot just got full"): each slot with its
 * state from the availability API, "Few left" included. A slot without a place (Full, or one that
 * has passed) is shown struck through and cannot be chosen; it keeps its place in the tab order
 * (`aria-disabled`) so its state can be read. The chosen one has `aria-pressed`.
 */
export function SlotChips({
  timeSlots,
  day,
  selected,
  onSelect,
  labelledBy,
}: {
  timeSlots: Availability["timeSlots"];
  day: AvailabilityDate;
  selected: string | null;
  onSelect: (slotId: string) => void;
  labelledBy: string;
}) {
  const { text } = useBookingSetup();
  const states = new Map(day.slots.map((slot) => [slot.id, slot.state]));

  return (
    <div role="group" aria-labelledby={labelledBy} className="grid w-full grid-cols-2 gap-3 sm:flex">
      {timeSlots.map((slot) => {
        const state = states.get(slot.id) ?? "OUTSIDE_WINDOW";
        const bookable = isBookable(state);
        const chosen = slot.id === selected && bookable;
        return (
          <button
            key={slot.id}
            type="button"
            aria-pressed={chosen}
            aria-disabled={!bookable || undefined}
            onClick={() => {
              if (bookable) onSelect(slot.id);
            }}
            className={cn(
              "flex min-w-0 flex-1 flex-col items-center gap-0.5 rounded-md px-3 py-3 leading-tight sm:px-4.5",
              chosen && "cursor-pointer bg-navy text-white",
              !chosen && bookable && "cursor-pointer border border-line bg-white text-navy hover:border-navy",
              !bookable && "cursor-not-allowed border border-line bg-subtle text-line-strong",
            )}
          >
            <span className={cn("text-body-sm leading-tight font-bold", !bookable && "line-through")}>
              {formatSlot(slot.start, slot.end)}
            </span>{" "}
            <span
              className={cn(
                "text-tiny leading-tight font-medium",
                chosen ? "text-on-navy" : bookable ? "text-muted" : "text-line-strong",
              )}
            >
              {chosen ? text.slotSelected : text.slotStates[state]}
            </span>
          </button>
        );
      })}
    </div>
  );
}
