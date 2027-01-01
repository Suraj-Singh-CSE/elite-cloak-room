import { settings } from "@elite-cloak-room/config";
import { addDays, daysBetween } from "@/app/book/_flow/dates";
import type {
  Availability,
  AvailabilityDate,
  BookingVisit,
  SavedAddress,
  SlotState,
} from "@/lib/api/booking-api";

/* Addresses and availability answers as the API gives them, for the tests of C3 and C4. */

export const hostelId = "3f2b8c1e-0000-4000-8000-00000000a001";
export const homeId = "3f2b8c1e-0000-4000-8000-00000000a002";
export const newId = "3f2b8c1e-0000-4000-8000-00000000a003";

export function savedAddress(overrides: Partial<SavedAddress> = {}): SavedAddress {
  return {
    id: hostelId,
    kind: "HOSTEL",
    label: null,
    locationId: "lpu",
    hostel: "BH-4",
    room: "512",
    house: null,
    street: null,
    landmark: "Near the main gate",
    city: null,
    state: null,
    pinCode: null,
    isDefault: true,
    createdAt: "2027-01-01T08:00:00Z",
    updatedAt: "2027-01-01T08:00:00Z",
    ...overrides,
  };
}

export const hostel = savedAddress();
export const home = savedAddress({
  id: homeId,
  kind: "HOME",
  hostel: null,
  room: null,
  house: "12 MG Road",
  street: "Sector 5",
  city: "Phagwara",
  state: "Punjab",
  pinCode: "144411",
  landmark: null,
  isDefault: false,
});

/** The pick-up of a booking: BH-4, Room 512, Sat 15 May 2027, 11 AM – 1 PM. */
export function pickupVisit(overrides: Partial<BookingVisit> = {}): BookingVisit {
  return {
    kind: "PICKUP",
    date: "2027-05-15",
    slotId: "midday",
    start: "11:00",
    end: "13:00",
    status: "SCHEDULED",
    addressId: hostelId,
    address: {
      kind: "HOSTEL",
      locationId: "lpu",
      hostel: "BH-4",
      room: "512",
      house: null,
      street: null,
      landmark: "Near the main gate",
      city: null,
      state: null,
      pinCode: null,
    },
    ...overrides,
  };
}

export type AvailabilityOptions = {
  today: string;
  firstDate: string;
  lastDate: string;
  /** Dates that differ: their state and, if given, the state of each slot. */
  dates?: Record<string, { state: SlotState; slots?: Record<string, SlotState> }>;
};

/**
 * The answer of GET /api/v1/availability for the query of a call: every date from `from` to `to`,
 * AVAILABLE inside the window, PAST, TOO_SOON or OUTSIDE_WINDOW outside it, with the returns'
 * included days and extra weeks counted as the backend counts them.
 */
export function availabilityAnswer(query: URLSearchParams, options: AvailabilityOptions): Availability {
  const kind = query.get("kind") === "RETURN" ? "RETURN" : "PICKUP";
  const from = query.get("from")!;
  const to = query.get("to")!;
  const pickupDate = query.get("pickupDate");
  const includedUntil =
    kind === "RETURN" && pickupDate ? addDays(pickupDate, settings.storage.includedDays - 1) : null;
  const slots = settings.visits.timeSlots;
  const dates: AvailabilityDate[] = [];
  for (let date = from; date <= to; date = addDays(date, 1)) {
    const daysAhead = daysBetween(options.today, date);
    const special = options.dates?.[date];
    const state: SlotState =
      special?.state ??
      (date < options.today
        ? "PAST"
        : date < options.firstDate
          ? "TOO_SOON"
          : date > options.lastDate
            ? "OUTSIDE_WINDOW"
            : "AVAILABLE");
    const inWindow = date >= options.firstDate && date <= options.lastDate;
    dates.push({
      date,
      state,
      daysAhead,
      notice: daysAhead < 0 ? null : daysAhead === 0 ? "SAME_DAY" : daysAhead < 2 ? "SHORT_NOTICE" : "FREE",
      sameDay: daysAhead === 0,
      tooSoon: state === "TOO_SOON",
      closed: state === "CLOSED",
      insideIncludedDays: includedUntil && inWindow ? date <= includedUntil : null,
      extraWeeks:
        includedUntil && inWindow ? Math.max(0, Math.ceil(daysBetween(includedUntil, date) / 7)) : null,
      slots: slots.map((slot) => ({
        id: slot.id,
        state: special?.slots?.[slot.id] ?? (state === "FEW_LEFT" ? "AVAILABLE" : state),
      })),
    });
  }
  return {
    kind,
    timeZone: "Asia/Kolkata",
    today: options.today,
    from,
    to,
    pickupDate,
    firstDate: options.firstDate,
    lastDate: options.lastDate,
    includedUntil,
    timeSlots: slots.map(({ id, start, end }) => ({ id, start, end })),
    dates,
  };
}
