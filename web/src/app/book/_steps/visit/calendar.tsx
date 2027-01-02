"use client";

import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from "react";
import { Banner } from "@/components/ui/banner";
import { messageForError } from "@/content/auth-errors";
import type { AvailabilityDate, IsoDate, SlotState } from "@/lib/api/booking-api";
import { cn } from "@/lib/cn";
import { useBookingSetup } from "../../_flow/config-context";
import {
  addDays,
  addMonths,
  formatLongDate,
  formatMonth,
  monthOf,
  monthWeeks,
  weekdayIndex,
  type IsoMonth,
} from "../../_flow/dates";
import type { MonthAvailability } from "./use-availability";

/** Dates that can be chosen: their best slot has a place left. */
export function isBookable(state: SlotState): boolean {
  return state === "AVAILABLE" || state === "FEW_LEFT";
}

/** How a date looks, on top of its state: the small line under the number and its frame. */
export type DayLook = {
  note?: { text: string; tone: "coral" | "success" | "warning" | "muted" };
  /** today: coral tint (same-day); early: green line (early-bird); last-day: coral line (C4). */
  accent?: "today" | "early" | "last-day";
  /** More words for screen readers, after the state: "early-bird 10% off". */
  description?: string;
};

const weekdays = [
  ["Mon", "Monday"],
  ["Tue", "Tuesday"],
  ["Wed", "Wednesday"],
  ["Thu", "Thursday"],
  ["Fri", "Friday"],
  ["Sat", "Saturday"],
  ["Sun", "Sunday"],
] as const;

const noteTones = {
  coral: "text-coral",
  success: "text-success",
  warning: "text-warning",
  muted: "text-line-strong",
} as const;

export type LegendEntry = { id: string; swatch: string; label: string };

/**
 * The month calendar of C3 and C4: ‹ May 2027 ›, the weekdays, the dates with their state from the
 * availability API, and the legend.
 *
 * Accessibility: an ARIA grid. One date is in the tab order at a time (the chosen one, otherwise
 * the first that can be booked); the arrow keys move a day or a week, Home and End to the start and
 * end of the week, Page Up and Page Down a month, also across months within the window. Each date
 * is a button whose name says the date, its state and what its line says ("Saturday, 15 May 2027,
 * available, free pick-up"); dates that cannot be booked stay focusable with `aria-disabled`, so
 * their state can be read too. The chosen date has `aria-selected` on its cell.
 */
export function Calendar({
  month,
  onMonthChange,
  minMonth,
  maxMonth,
  availability,
  selected,
  onSelect,
  look,
  legend,
  describedBy,
}: {
  month: IsoMonth;
  onMonthChange: (month: IsoMonth) => void;
  minMonth: IsoMonth;
  maxMonth: IsoMonth;
  availability: MonthAvailability & { reload: () => void };
  selected: IsoDate | null;
  onSelect: (day: AvailabilityDate) => void;
  look: (day: AvailabilityDate, selected: boolean) => DayLook;
  legend: LegendEntry[];
  describedBy?: string;
}) {
  const { text } = useBookingSetup();
  const ids = useId();
  const titleId = `${ids}-month`;
  const grid = useRef<HTMLDivElement>(null);
  const [focusDate, setFocusDate] = useState<IsoDate | null>(selected);
  const moveFocus = useRef(false);

  const days = new Map<IsoDate, AvailabilityDate>(
    (availability.data?.dates ?? []).map((day) => [day.date, day]),
  );
  const weeks = monthWeeks(month);
  const firstBookable = [...days.values()].find((day) => isBookable(day.state))?.date;
  const activeDate =
    focusDate && monthOf(focusDate) === month
      ? focusDate
      : selected && monthOf(selected) === month
        ? selected
        : (firstBookable ?? `${month}-01`);

  useEffect(() => {
    if (!moveFocus.current) return;
    const button = grid.current?.querySelector<HTMLButtonElement>(`[data-date="${activeDate}"]`);
    if (button) {
      moveFocus.current = false;
      button.focus();
    }
  }, [activeDate, month]);

  function go(target: IsoDate) {
    const targetMonth = monthOf(target);
    if (targetMonth < minMonth || targetMonth > maxMonth) return;
    setFocusDate(target);
    moveFocus.current = true;
    if (targetMonth !== month) onMonthChange(targetMonth);
  }

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    const from = activeDate;
    const day = from.slice(8);
    const moves: Record<string, () => IsoDate> = {
      ArrowLeft: () => addDays(from, -1),
      ArrowRight: () => addDays(from, 1),
      ArrowUp: () => addDays(from, -7),
      ArrowDown: () => addDays(from, 7),
      Home: () => addDays(from, -weekdayIndex(from)),
      End: () => addDays(from, 6 - weekdayIndex(from)),
      // 31 Mar → Page Down → 30 Apr.
      PageUp: () => clampToMonth(day, addMonths(monthOf(from), -1)),
      PageDown: () => clampToMonth(day, addMonths(monthOf(from), 1)),
    };
    const move = moves[event.key];
    if (!move) return;
    event.preventDefault();
    go(move());
  }

  const loading = availability.status === "loading";
  const canGoBack = month > minMonth;
  const canGoOn = month < maxMonth;
  const legendId = `${ids}-legend`;

  return (
    <div className="flex w-full flex-col gap-2">
      <div className="flex w-full items-center justify-between pb-1">
        <MonthButton
          label={text.previousMonth}
          disabled={!canGoBack}
          onClick={() => onMonthChange(addMonths(month, -1))}
        >
          ‹
        </MonthButton>
        <h3 id={titleId} aria-live="polite" className="text-body leading-tight font-bold text-ink">
          {formatMonth(month)}
        </h3>
        <MonthButton
          label={text.nextMonth}
          disabled={!canGoOn}
          onClick={() => onMonthChange(addMonths(month, 1))}
        >
          ›
        </MonthButton>
      </div>

      <div
        ref={grid}
        role="grid"
        aria-labelledby={titleId}
        aria-describedby={[legendId, describedBy].filter(Boolean).join(" ")}
        aria-busy={loading || undefined}
        onKeyDown={onKeyDown}
        className="flex w-full flex-col gap-1.5 sm:gap-2"
      >
        <div role="row" className="flex w-full gap-1.5 sm:gap-2">
          {weekdays.map(([short, long]) => (
            <div
              key={short}
              role="columnheader"
              aria-label={long}
              className="flex h-8 min-w-0 flex-1 items-center justify-center text-caption leading-tight font-bold text-muted sm:h-12"
            >
              {short}
            </div>
          ))}
        </div>
        {weeks.map((week) => (
          <div key={week.find(Boolean)} role="row" className="flex w-full gap-1.5 sm:gap-2">
            {week.map((date, index) =>
              date === null ? (
                <div key={`empty-${index}`} role="gridcell" className="h-12 min-w-0 flex-1" />
              ) : (
                <DayCell
                  key={date}
                  date={date}
                  day={days.get(date)}
                  loading={loading}
                  selected={date === selected}
                  tabbable={date === activeDate}
                  look={look}
                  onFocus={() => setFocusDate(date)}
                  onSelect={onSelect}
                />
              ),
            )}
          </div>
        ))}
      </div>

      <div aria-live="polite" className="text-label text-muted">
        {loading ? text.datesLoading : ""}
      </div>
      {availability.status === "failed" && (
        <Banner className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
          <span>
            {text.datesFailed} {messageForError(availability.error)}
          </span>
          <button
            type="button"
            onClick={availability.reload}
            className="cursor-pointer font-bold underline underline-offset-2"
          >
            {text.tryAgain}
          </button>
        </Banner>
      )}

      <ul id={legendId} className="flex flex-wrap gap-x-5 gap-y-2 pt-1.5">
        {legend.map((entry) => (
          <li
            key={entry.id}
            className="flex items-center gap-2 text-caption leading-tight font-medium text-muted"
          >
            <span aria-hidden="true" className={cn("size-3 shrink-0 rounded-[3px]", entry.swatch)} />
            {entry.label}
          </li>
        ))}
      </ul>
    </div>
  );
}

function clampToMonth(day: string, month: IsoMonth): IsoDate {
  const last = addDays(`${addMonths(month, 1)}-01`, -1);
  return Number(day) > Number(last.slice(8)) ? last : `${month}-${day}`;
}

function MonthButton({
  label,
  disabled,
  onClick,
  children,
}: {
  label: string;
  disabled: boolean;
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <button
      type="button"
      aria-label={label}
      disabled={disabled}
      onClick={onClick}
      className="-m-2.5 flex size-11 cursor-pointer items-center justify-center rounded-full text-title leading-none font-bold text-navy hover:bg-lavender-soft disabled:cursor-not-allowed disabled:text-muted disabled:hover:bg-transparent"
    >
      <span aria-hidden="true">{children}</span>
    </button>
  );
}

function DayCell({
  date,
  day,
  loading,
  selected,
  tabbable,
  look,
  onFocus,
  onSelect,
}: {
  date: IsoDate;
  day: AvailabilityDate | undefined;
  loading: boolean;
  selected: boolean;
  tabbable: boolean;
  look: (day: AvailabilityDate, selected: boolean) => DayLook;
  onFocus: () => void;
  onSelect: (day: AvailabilityDate) => void;
}) {
  const { text } = useBookingSetup();
  const bookable = !loading && day !== undefined && isBookable(day.state);
  const details = day && !loading ? look(day, selected) : {};
  const state = day && !loading ? text.dateStates[day.state] : text.datesLoading;
  const name = [
    formatLongDate(date),
    state,
    details.description,
    selected ? text.dateSelected : undefined,
  ]
    .filter(Boolean)
    .join(", ");

  return (
    <div role="gridcell" aria-selected={selected} className="min-w-0 flex-1">
      <button
        type="button"
        data-date={date}
        tabIndex={tabbable ? 0 : -1}
        aria-label={name}
        aria-disabled={!bookable || undefined}
        onFocus={onFocus}
        onClick={() => {
          if (bookable && day) onSelect(day);
        }}
        className={cn(
          "flex h-12 w-full flex-col items-center justify-center gap-px rounded-md text-body-md leading-tight font-bold",
          !bookable && "cursor-not-allowed bg-white text-line-strong",
          bookable && !selected && "cursor-pointer border bg-white text-ink hover:border-navy",
          bookable && !selected && !details.accent && "border-divider",
          bookable && !selected && details.accent === "early" && "border-success-line",
          bookable && !selected && details.accent === "last-day" && "border-coral",
          bookable && !selected && details.accent === "today" && "border-coral-soft bg-coral-soft",
          selected && "cursor-pointer bg-navy text-white",
        )}
      >
        <span>{Number(date.slice(8))}</span>
        {details.note && (
          <span
            aria-hidden="true"
            className={cn(
              "text-micro leading-tight",
              selected ? "text-on-navy" : bookable ? noteTones[details.note.tone] : "text-line-strong",
            )}
          >
            {details.note.text}
          </span>
        )}
      </button>
    </div>
  );
}
