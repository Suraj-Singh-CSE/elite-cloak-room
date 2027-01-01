import type { IsoDate } from "@/lib/api/booking-api";

/*
 * Date arithmetic of the C3/C4 calendars. Every date is an Indian date without a time (`YYYY-MM-DD`,
 * Asia/Kolkata, as the API gives it), so it is computed in UTC and never in the browser's time zone.
 * A month is `YYYY-MM`.
 */

export type IsoMonth = string;

const dayMs = 24 * 60 * 60 * 1000;

function toUtc(date: IsoDate): number {
  return Date.UTC(
    Number(date.slice(0, 4)),
    Number(date.slice(5, 7)) - 1,
    Number(date.slice(8, 10)),
  );
}

function fromUtc(time: number): IsoDate {
  return new Date(time).toISOString().slice(0, 10);
}

export function isIsoDate(value: unknown): value is IsoDate {
  return typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value);
}

export function addDays(date: IsoDate, days: number): IsoDate {
  return fromUtc(toUtc(date) + days * dayMs);
}

/** Whole days from `from` to `to` (negative when `to` is earlier). */
export function daysBetween(from: IsoDate, to: IsoDate): number {
  return Math.round((toUtc(to) - toUtc(from)) / dayMs);
}

export function monthOf(date: IsoDate): IsoMonth {
  return date.slice(0, 7);
}

export function addMonths(month: IsoMonth, months: number): IsoMonth {
  const year = Number(month.slice(0, 4));
  const index = Number(month.slice(5, 7)) - 1 + months;
  const date = new Date(Date.UTC(year, index, 1));
  return date.toISOString().slice(0, 7);
}

/** The first and the last day of a month: one availability call (at most 31 days, under 62). */
export function monthRange(month: IsoMonth): { from: IsoDate; to: IsoDate } {
  const from = `${month}-01`;
  const to = addDays(`${addMonths(month, 1)}-01`, -1);
  return { from, to };
}

/** Monday = 0 … Sunday = 6. */
export function weekdayIndex(date: IsoDate): number {
  return (new Date(toUtc(date)).getUTCDay() + 6) % 7;
}

/** The weeks of a month, Monday first; null where a day of another month would be. */
export function monthWeeks(month: IsoMonth): (IsoDate | null)[][] {
  const { from, to } = monthRange(month);
  const weeks: (IsoDate | null)[][] = [];
  let week: (IsoDate | null)[] = Array.from({ length: weekdayIndex(from) }, () => null);
  for (let date = from; date <= to; date = addDays(date, 1)) {
    week.push(date);
    if (week.length === 7) {
      weeks.push(week);
      week = [];
    }
  }
  if (week.length > 0) weeks.push([...week, ...Array.from({ length: 7 - week.length }, () => null)]);
  return weeks;
}

/** Today in India, for the first month shown before the API has answered with its own `today`. */
export function todayInIndia(now = new Date()): IsoDate {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Kolkata",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(now);
}

/**
 * The last included storage day: the pick-up date is day 1, as the backend counts
 * (`VisitCalendar`): 60 days from 15 May end on 13 Jul.
 */
export function lastIncludedDay(pickupDate: IsoDate, includedDays: number): IsoDate {
  return addDays(pickupDate, includedDays - 1);
}

const monthTitle = new Intl.DateTimeFormat("en-IN", {
  month: "long",
  year: "numeric",
  timeZone: "UTC",
});
const longDate = new Intl.DateTimeFormat("en-IN", {
  weekday: "long",
  day: "numeric",
  month: "long",
  year: "numeric",
  timeZone: "UTC",
});
const weekdayDayMonth = new Intl.DateTimeFormat("en-IN", {
  weekday: "long",
  day: "numeric",
  month: "long",
  timeZone: "UTC",
});
const dayMonthYear = new Intl.DateTimeFormat("en-IN", {
  day: "numeric",
  month: "short",
  year: "numeric",
  timeZone: "UTC",
});

/** "May 2027". */
export function formatMonth(month: IsoMonth): string {
  return monthTitle.format(new Date(toUtc(`${month}-01`)));
}

/** "Saturday, 15 May 2027" (what a screen reader hears for a date). */
export function formatLongDate(date: IsoDate): string {
  return longDate.format(new Date(toUtc(date))).replace(/^(\w+) /, "$1, ");
}

/** "Saturday, 15 May" (under "Time slot"). */
export function formatWeekdayDayMonth(date: IsoDate): string {
  return weekdayDayMonth.format(new Date(toUtc(date))).replace(/^(\w+) /, "$1, ");
}

/** "13 Jul 2027". */
export function formatDayMonthYear(date: IsoDate): string {
  return dayMonthYear.format(new Date(toUtc(date)));
}
