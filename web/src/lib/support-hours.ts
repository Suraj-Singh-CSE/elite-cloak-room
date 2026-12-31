import type { Settings } from "@elite-cloak-room/config";

export type SupportHours = Settings["support"]["hours"][number];
type Day = SupportHours["days"][number];

const week: readonly Day[] = ["mon", "tue", "wed", "thu", "fri", "sat", "sun"];

const shortNames: Record<Day, string> = {
  mon: "Mon",
  tue: "Tue",
  wed: "Wed",
  thu: "Thu",
  fri: "Fri",
  sat: "Sat",
  sun: "Sun",
};

const fullNames: Record<Day, string> = {
  mon: "Monday",
  tue: "Tuesday",
  wed: "Wednesday",
  thu: "Thursday",
  fri: "Friday",
  sat: "Saturday",
  sun: "Sunday",
};

/** "09:00" gives "9 AM", "20:00" gives "8 PM", "09:30" gives "9:30 AM". */
export function formatTime(time: string): string {
  const match = /^(\d{2}):(\d{2})$/.exec(time);
  if (!match) throw new Error(`A time must look like "09:00", not "${time}"`);
  const hours = Number(match[1]);
  const minutes = match[2];
  const period = hours < 12 ? "AM" : "PM";
  const hour = hours % 12 === 0 ? 12 : hours % 12;
  return `${hour}${minutes === "00" ? "" : `:${minutes}`} ${period}`;
}

/**
 * The days of one set of hours. A single day is written in full ("Sunday"), days in a row as a
 * range ("Mon – Sat"), other days as a list ("Mon, Wed"). `compact` drops the spaces in a range.
 */
export function formatDays(days: readonly Day[], { compact = false } = {}): string {
  const sorted = week.filter((day) => days.includes(day));
  const [first, ...rest] = sorted;
  if (!first) return "";
  if (rest.length === 0) return fullNames[first];
  const last = rest[rest.length - 1] ?? first;
  const inARow = week.indexOf(last) - week.indexOf(first) === sorted.length - 1;
  if (inARow && sorted.length > 2) {
    return `${shortNames[first]}${compact ? "–" : " – "}${shortNames[last]}`;
  }
  return sorted.map((day) => shortNames[day]).join(", ");
}

/** "9 AM – 8 PM". */
export function formatOpeningTimes({ opens, closes }: SupportHours): string {
  return `${formatTime(opens)} – ${formatTime(closes)}`;
}

/** One row per set of hours, in the order of the settings file. */
export function supportHoursRows(hours: readonly SupportHours[]) {
  return hours.map((entry) => ({
    id: entry.id,
    days: formatDays(entry.days),
    times: formatOpeningTimes(entry),
  }));
}

/** The first set of hours on one line, as on the "Call us" card: "Mon–Sat · 9 AM – 8 PM". */
export function supportHoursSummary(hours: readonly SupportHours[]): string | undefined {
  const [main] = hours;
  return main && `${formatDays(main.days, { compact: true })} · ${formatOpeningTimes(main)}`;
}
