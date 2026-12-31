/*
 * Dates of the example timeline on "How it works". The example has no year, so a year without
 * 29 February is used; counting is done in UTC, so a time zone cannot shift a date.
 */

const exampleYear = 2027;
const monthNames = [
  "Jan",
  "Feb",
  "Mar",
  "Apr",
  "May",
  "Jun",
  "Jul",
  "Aug",
  "Sep",
  "Oct",
  "Nov",
  "Dec",
];
const dayInMs = 24 * 60 * 60 * 1000;

export type TimelineExample = {
  /** Month 1 to 12 and day of the month of the booking. */
  bookedOn: { month: number; day: number };
  /** Days from the booking to the pick-up. */
  daysToPickUp: number;
  /** Days of storage included, from packages/config. */
  includedDays: number;
};

export type TimelineDates = { bookedOn: string; pickUp: string; storedUntil: string };

/** "15 May". */
function format(date: Date): string {
  return `${date.getUTCDate()} ${monthNames[date.getUTCMonth()]}`;
}

/** The booking, pick-up and drop-off dates: storage starts at pick-up and lasts includedDays. */
export function timelineDates({
  bookedOn,
  daysToPickUp,
  includedDays,
}: TimelineExample): TimelineDates {
  const booked = Date.UTC(exampleYear, bookedOn.month - 1, bookedOn.day);
  const pickUp = booked + daysToPickUp * dayInMs;
  const dropOff = pickUp + includedDays * dayInMs;
  return {
    bookedOn: format(new Date(booked)),
    pickUp: format(new Date(pickUp)),
    storedUntil: format(new Date(dropOff)),
  };
}
