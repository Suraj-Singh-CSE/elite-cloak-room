import { authorizedRequest, authorizedRequestWithStatus } from "./client";

/*
 * One typed function per booking, address, availability and payment address of the API (parts
 * 3.2–3.4). Bodies and answers match backend/README.md: "Bookings API (part 3.3)", "Addresses API
 * (part 3.3)", "GET /api/v1/availability" and "Payments". Every call needs the login and goes through
 * `authorizedRequest`; errors are thrown as ApiError (see api-error.ts, and `messageForError`).
 *
 * Requests carry choices only. No type here has a field for an amount: the API works out every
 * price itself and ignores one sent by the browser anyway (docs/security.md).
 */

// ---- Shared values ----

/** `YYYY-MM-DD`, a date in Asia/Kolkata. */
export type IsoDate = string;
/** An ISO 8601 instant, such as `2027-01-01T10:30:00Z`. */
export type IsoInstant = string;

export type BookingPlan = "BASIC" | "GROUP" | "CUSTOM";

export type BookingStatus =
  | "DRAFT"
  | "AWAITING_PAYMENT"
  | "CONFIRMED"
  | "PICKED_UP"
  | "IN_STORAGE"
  | "OUT_FOR_DELIVERY"
  | "DELIVERED"
  | "CANCELLED"
  | "EXPIRED";

/** 1 Plan, 2 Items, 3 Pick-up, 4 Storage, 5 Pay (C1–C5). */
export type DraftStep = 1 | 2 | 3 | 4 | 5;

export type VisitKind = "PICKUP" | "RETURN";
export type VisitStatus = "SCHEDULED" | "DONE" | "MISSED" | "CANCELLED";
export type AddressKind = "HOSTEL" | "HOME" | "OTHER";

export type PriceLineKind =
  | "PLAN"
  | "ADD_ON"
  | "PACKING"
  | "EXTRA_WEEKS"
  | "VISITS"
  | "SHORT_NOTICE_FEE"
  | "SAME_DAY_FEE"
  | "DISCOUNT_EARLY_BIRD"
  | "DISCOUNT_REFERRAL";

export type PaymentStatus =
  | "CREATED"
  | "AUTHORIZED"
  | "CAPTURED"
  | "FAILED"
  | "REFUNDED"
  | "PARTIALLY_REFUNDED";

export type PaymentMethod = "UPI" | "CARD" | "NETBANKING" | "WALLET" | "EMI" | "PAYLATER";

// ---- Bookings ----

export type BookingItem = {
  itemId: string;
  source: "PLAN_INCLUDED" | "ADD_ON";
  quantity: number;
};

/** The copy of the address that a visit keeps. Fields of the other kind are null. */
export type VisitAddress = {
  kind: AddressKind;
  locationId: string;
  hostel: string | null;
  room: string | null;
  house: string | null;
  street: string | null;
  landmark: string | null;
  city: string | null;
  state: string | null;
  pinCode: string | null;
};

export type BookingVisit = {
  kind: VisitKind;
  date: IsoDate;
  slotId: string;
  /** `HH:mm` in Asia/Kolkata. */
  start: string;
  end: string;
  status: VisitStatus;
  /** The saved address the copy came from, or null. */
  addressId: string | null;
  address: VisitAddress;
};

/** A line of the price worked out by the server (C5, D16). Show `label` and `amountPaise` as they are. */
export type PriceLine = {
  kind: PriceLineKind;
  label: string;
  quantity: number;
  unitPaise: number;
  amountPaise: number;
};

/** The newest payment of a booking: no Razorpay id, signature or key. */
export type BookingPayment = {
  status: PaymentStatus;
  method: PaymentMethod | null;
  amountPaise: number;
  refundedPaise: number;
  capturedAt: IsoInstant | null;
};

/** A booking, as every booking address answers it (`BookingViews.BookingView`). */
export type BookingView = {
  id: string;
  /** The public Booking ID, `ECR-` and 8 characters (docs/decisions.md). */
  reference: string;
  /** Send it back with every change, price and cancel. */
  version: number;
  status: BookingStatus;
  plan: BookingPlan;
  locationId: string;
  draftStep: DraftStep | null;
  storageDays: number;
  /** The last included storage day, once a pick-up date is chosen. */
  includedUntil: IsoDate | null;
  extraWeeks: number;
  packing: boolean;
  whatsappUpdates: boolean;
  customerNote: string | null;
  items: BookingItem[];
  /** Item id to quantity, the add-ons only. */
  addOns: Record<string, number>;
  pickup: BookingVisit | null;
  /** null is "Decide later", or not chosen yet. */
  return: BookingVisit | null;
  /** Empty for a draft: a draft has no price (the website shows its estimate). */
  priceLines: PriceLine[];
  subtotalPaise: number | null;
  discountPaise: number | null;
  totalPaise: number | null;
  currency: "INR" | (string & {});
  quoteExpiresAt: IsoInstant | null;
  payment: BookingPayment | null;
  createdAt: IsoInstant;
  updatedAt: IsoInstant;
  confirmedAt: IsoInstant | null;
  cancelledAt: IsoInstant | null;
};

/** One booking of the list. */
export type BookingSummary = Pick<
  BookingView,
  | "id"
  | "reference"
  | "version"
  | "status"
  | "plan"
  | "locationId"
  | "draftStep"
  | "totalPaise"
  | "quoteExpiresAt"
  | "createdAt"
  | "updatedAt"
> & { pickupDate: IsoDate | null; pickupSlotId: string | null };

export type BookingPage = {
  bookings: BookingSummary[];
  /** Pass as `before` for the next page; null on the last one. */
  nextBefore: string | null;
};

export type CreateBookingRequest = {
  plan: BookingPlan;
  locationId: string;
  /** Give back the newest draft of the same plan and location, if there is one. */
  resumeDraft?: boolean;
};

/** A pick-up or a dated return: all three, at one of the caller's saved addresses. */
export type VisitChoice = { date: IsoDate; slotId: string; addressId: string };

/** "Decide later" (C4): no return visit, and the extra weeks bought by hand. */
export type DecideLaterChoice = { decideLater: true; extraWeeks?: number };

/**
 * A change of a draft (C2–C4). Every field is optional; a field left out is not changed. The
 * version is added by `updateBooking`. There is no field for a price, on purpose.
 */
export type BookingPatch = {
  /** Item id to quantity (1–20) of items with `canBeAddOn`; replaces the add-ons as a whole. */
  addOns?: Record<string, number>;
  /** true only while `features.packing` is on. */
  packing?: boolean;
  /** At most 500 characters; "" removes it. */
  customerNote?: string;
  whatsappUpdates?: boolean;
  /** The step to resume at. */
  draftStep?: DraftStep;
  pickup?: VisitChoice;
  return?: VisitChoice | DecideLaterChoice;
};

export type CreatedBooking = {
  booking: BookingView;
  /** true when the API gave back an existing draft (200), false for a new one (201). */
  resumed: boolean;
};

const bookingsPath = "/api/v1/bookings";

/** The id of a booking is a UUID; checking it first keeps odd text out of the address. */
const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function isUuid(value: unknown): value is string {
  return typeof value === "string" && uuidPattern.test(value);
}

function idPath(base: string, id: string): string {
  if (!isUuid(id)) throw new TypeError("Not an id");
  return `${base}/${id}`;
}

/** 201 a new DRAFT, or 200 the draft resumed with `resumeDraft: true`. */
export async function createBooking(body: CreateBookingRequest): Promise<CreatedBooking> {
  const { status, body: booking } = await authorizedRequestWithStatus<BookingView>(bookingsPath, {
    method: "POST",
    body,
  });
  return { booking, resumed: status === 200 };
}

/** The caller's bookings, the newest first. */
export function listBookings(
  options: { limit?: number; before?: string; signal?: AbortSignal } = {},
): Promise<BookingPage> {
  const query = new URLSearchParams();
  if (options.limit !== undefined) query.set("limit", String(options.limit));
  if (options.before !== undefined) {
    if (!isUuid(options.before)) throw new TypeError("Not an id");
    query.set("before", options.before);
  }
  const search = query.size > 0 ? `?${query}` : "";
  return authorizedRequest(`${bookingsPath}${search}`, { signal: options.signal });
}

/** 404 for a booking that does not exist or is someone else's: the API answers both the same. */
export function getBooking(id: string, signal?: AbortSignal): Promise<BookingView> {
  return authorizedRequest(idPath(bookingsPath, id), { signal });
}

/** 409 `booking-changed` when `version` is not the booking's any more. */
export function updateBooking(
  id: string,
  version: number,
  patch: BookingPatch,
): Promise<BookingView> {
  return authorizedRequest(idPath(bookingsPath, id), {
    method: "PATCH",
    body: { ...patch, version },
  });
}

/** Prices the booking on the server and holds its places: the only way to AWAITING_PAYMENT. */
export function quoteBooking(id: string, version: number): Promise<BookingView> {
  return authorizedRequest(`${idPath(bookingsPath, id)}/quote`, {
    method: "POST",
    body: { version },
  });
}

/** DRAFT or AWAITING_PAYMENT only (Phase 3). */
export function cancelBooking(id: string, version: number): Promise<BookingView> {
  return authorizedRequest(`${idPath(bookingsPath, id)}/cancel`, {
    method: "POST",
    body: { version },
  });
}

// ---- Addresses (D15, C3) ----

export type SavedAddress = {
  id: string;
  kind: AddressKind;
  label: string | null;
  locationId: string;
  hostel: string | null;
  room: string | null;
  house: string | null;
  street: string | null;
  landmark: string | null;
  city: string | null;
  state: string | null;
  pinCode: string | null;
  isDefault: boolean;
  createdAt: IsoInstant;
  updatedAt: IsoInstant;
};

export type HostelAddressInput = {
  kind: "HOSTEL";
  locationId: string;
  label?: string;
  hostel: string;
  room: string;
  landmark?: string;
};

export type HomeAddressInput = {
  kind: "HOME" | "OTHER";
  locationId: string;
  label?: string;
  house: string;
  street: string;
  landmark?: string;
  city: string;
  state: string;
  /** 6 digits, not starting with 0. */
  pinCode: string;
};

export type AddressInput = (HostelAddressInput | HomeAddressInput) & { makeDefault?: boolean };

const addressesPath = "/api/v1/addresses";

/** Not archived, the oldest first. */
export async function listAddresses(signal?: AbortSignal): Promise<SavedAddress[]> {
  const page = await authorizedRequest<{ addresses: SavedAddress[] }>(addressesPath, { signal });
  return page.addresses;
}

/** 409 `too-many-addresses` at 10. The first address saved is the default. */
export function createAddress(body: AddressInput): Promise<SavedAddress> {
  return authorizedRequest(addressesPath, { method: "POST", body });
}

/** Replaces every field, or with `{ makeDefault: true }` only makes it the default. */
export function updateAddress(
  id: string,
  body: AddressInput | { makeDefault: true },
): Promise<SavedAddress> {
  return authorizedRequest(idPath(addressesPath, id), { method: "PATCH", body });
}

/** 204: archived (bookings keep their copy). */
export function deleteAddress(id: string): Promise<void> {
  return authorizedRequest(idPath(addressesPath, id), { method: "DELETE" });
}

// ---- Dates and slots (C3, C4) ----

export type SlotState =
  | "AVAILABLE"
  | "FEW_LEFT"
  | "FULL"
  | "PAST"
  | "CLOSED"
  | "TOO_SOON"
  | "OUTSIDE_WINDOW";

export type AvailabilityDate = {
  date: IsoDate;
  /** That of the best slot, or why the date cannot be booked. */
  state: SlotState;
  daysAhead: number;
  /** null for a past date. */
  notice: "SAME_DAY" | "SHORT_NOTICE" | "FREE" | null;
  sameDay: boolean;
  tooSoon: boolean;
  closed: boolean;
  /** Returns inside the window only; null otherwise. */
  insideIncludedDays: boolean | null;
  extraWeeks: number | null;
  slots: { id: string; state: SlotState }[];
};

export type Availability = {
  kind: VisitKind;
  timeZone: string;
  today: IsoDate;
  from: IsoDate;
  to: IsoDate;
  pickupDate: IsoDate | null;
  firstDate: IsoDate | null;
  lastDate: IsoDate | null;
  /** Returns only. */
  includedUntil: IsoDate | null;
  timeSlots: { id: string; start: string; end: string }[];
  dates: AvailabilityDate[];
};

export type AvailabilityQuery =
  | { kind: "PICKUP"; from: IsoDate; to: IsoDate }
  | { kind: "RETURN"; from: IsoDate; to: IsoDate; pickupDate: IsoDate };

/** At most 62 days per call. Places left only as Available / Few left / Full, never counts. */
export function getAvailability(
  query: AvailabilityQuery,
  signal?: AbortSignal,
): Promise<Availability> {
  const params = new URLSearchParams({ kind: query.kind, from: query.from, to: query.to });
  if (query.kind === "RETURN") params.set("pickupDate", query.pickupDate);
  return authorizedRequest(`/api/v1/availability?${params}`, { signal });
}

// ---- Payments (C5, C6) ----

/** What Razorpay's checkout needs. The amount is the booking's total on the server. */
export type PaymentStart = {
  keyId: string;
  orderId: string;
  amountPaise: number;
  currency: "INR";
  bookingReference: string;
  prefill: { name: string };
};

/** The checkout's answer, passed on as it is. */
export type CheckoutResult = {
  razorpay_order_id: string;
  razorpay_payment_id: string;
  razorpay_signature: string;
};

/** A second call gives back the open order of the same amount. */
export function startPayment(bookingId: string): Promise<PaymentStart> {
  return authorizedRequest(`${idPath(bookingsPath, bookingId)}/payments`, { method: "POST" });
}

/** Never confirms: only the signed webhook does. "processing" until it has arrived. */
export function verifyPayment(
  bookingId: string,
  result: CheckoutResult,
): Promise<{ status: "processing" | "confirmed" }> {
  return authorizedRequest(`${idPath(bookingsPath, bookingId)}/payments/verify`, {
    method: "POST",
    body: result,
  });
}
