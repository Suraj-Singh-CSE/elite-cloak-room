import type { BookingVisit, IsoDate, VisitAddress } from "@/lib/api/booking-api";

/*
 * How the flow writes dates, time slots and addresses, as in C3–C5: "Sat 15 May", "11 AM – 1 PM",
 * "BH-4, Room 512, LPU Campus". Dates of the API are Indian dates without a time, so they are read
 * and written in UTC, never in the browser's time zone.
 */

const dayMonth = new Intl.DateTimeFormat("en-IN", { day: "numeric", month: "short", timeZone: "UTC" });
const weekday = new Intl.DateTimeFormat("en-IN", { weekday: "short", timeZone: "UTC" });

function dateOf(value: IsoDate): Date | null {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return null;
  const date = new Date(`${value}T00:00:00Z`);
  return Number.isNaN(date.getTime()) ? null : date;
}

/** "15 May". */
export function formatDayMonth(value: IsoDate): string {
  const date = dateOf(value);
  return date ? dayMonth.format(date) : value;
}

/** "Sat 15 May". */
export function formatVisitDate(value: IsoDate): string {
  const date = dateOf(value);
  return date ? `${weekday.format(date)} ${dayMonth.format(date)}` : value;
}

/** "09:00" is "9 AM", "13:30" is "1:30 PM". */
export function formatTime(value: string): string {
  const match = /^(\d{2}):(\d{2})$/.exec(value);
  if (!match) return value;
  const hours = Number(match[1]);
  const minutes = match[2];
  const suffix = hours < 12 ? "AM" : "PM";
  const hour12 = hours % 12 === 0 ? 12 : hours % 12;
  return minutes === "00" ? `${hour12} ${suffix}` : `${hour12}:${minutes} ${suffix}`;
}

/** "11 AM – 1 PM"; "9 – 11 AM" when both ends are in the same half of the day, as in C3. */
export function formatSlot(start: string, end: string): string {
  const from = formatTime(start);
  const to = formatTime(end);
  const sameHalf = / (AM|PM)$/.exec(from)?.[1];
  if (sameHalf && to.endsWith(` ${sameHalf}`)) return `${from.slice(0, -3)} – ${to}`;
  return `${from} – ${to}`;
}

/** "BH-4, Room 512, LPU Campus" or "12 MG Road, Sector 5, Phagwara". */
export function formatAddress(address: VisitAddress, locationName: string): string {
  const parts =
    address.kind === "HOSTEL"
      ? [address.hostel, address.room && `Room ${address.room}`, locationName]
      : [address.house, address.street, address.city];
  return parts.filter(Boolean).join(", ");
}

/** "BH-4, Room 512" or "12 MG Road, Sector 5": the summary card and C4's "Same as pick-up". */
export function formatShortAddress(address: Pick<VisitAddress, "kind" | "hostel" | "room" | "house" | "street">): string {
  const parts =
    address.kind === "HOSTEL"
      ? [address.hostel, address.room && `Room ${address.room}`]
      : [address.house, address.street];
  return parts.filter(Boolean).join(", ");
}

/** "BH-4, Room 512 · Sat 15 May · 11 AM – 1 PM", as the summary card of C3–C5 shows a visit. */
export function formatVisitShort(visit: BookingVisit): string {
  return [formatShortAddress(visit.address), formatVisitDate(visit.date), formatSlot(visit.start, visit.end)]
    .filter(Boolean)
    .join(" · ");
}

/** "BH-4, Room 512, LPU Campus · Sat 15 May · 11 AM – 1 PM". */
export function formatVisit(visit: BookingVisit, locationName: string): string {
  return [
    formatAddress(visit.address, locationName),
    formatVisitDate(visit.date),
    formatSlot(visit.start, visit.end),
  ]
    .filter(Boolean)
    .join(" · ");
}
