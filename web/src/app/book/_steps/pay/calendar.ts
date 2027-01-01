import type { BookingView } from "@/lib/api/booking-api";

/*
 * "Add to calendar" of C6: an iCalendar file (RFC 5545) with the pick-up, made in the browser from
 * the booking. Dates and times of the API are Indian (Asia/Kolkata, always UTC+5:30, no summer
 * time), so they are written in UTC and need no time zone block.
 */

const indiaOffsetMs = (5 * 60 + 30) * 60 * 1000;

/** Text of a property: backslashes, semicolons, commas and line breaks escaped. */
function escapeText(value: string): string {
  return value.replace(/[\\;,]/g, (match) => `\\${match}`).replace(/\r?\n/g, "\\n");
}

/** `20270515T053000Z` from an Indian "2027-05-15" and "11:00". */
function utcStamp(date: string, time: string): string {
  const [year, month, day] = date.split("-").map(Number);
  const [hours, minutes] = time.split(":").map(Number);
  const utc = Date.UTC(year!, month! - 1, day!, hours!, minutes!) - indiaOffsetMs;
  return basic(new Date(utc));
}

function basic(date: Date): string {
  return date
    .toISOString()
    .replace(/[-:]/g, "")
    .replace(/\.\d{3}/, "");
}

export function calendarFile(
  booking: BookingView,
  { title, location, now = new Date() }: { title: string; location: string; now?: Date },
): { name: string; contents: string } {
  const pickup = booking.pickup;
  if (!pickup) throw new Error("The booking has no pick-up");
  const lines = [
    "BEGIN:VCALENDAR",
    "VERSION:2.0",
    "PRODID:-//Elite Cloak Room//Booking//EN",
    "CALSCALE:GREGORIAN",
    "BEGIN:VEVENT",
    `UID:${booking.id}-pickup@elitecloakroom`,
    `DTSTAMP:${basic(now)}`,
    `DTSTART:${utcStamp(pickup.date, pickup.start)}`,
    `DTEND:${utcStamp(pickup.date, pickup.end)}`,
    `SUMMARY:${escapeText(title)}`,
    `LOCATION:${escapeText(location)}`,
    `DESCRIPTION:${escapeText(`Booking ID: ${booking.reference}`)}`,
    "END:VEVENT",
    "END:VCALENDAR",
  ];
  return {
    name: `elite-cloak-room-${booking.reference}.ics`,
    contents: `${lines.join("\r\n")}\r\n`,
  };
}
