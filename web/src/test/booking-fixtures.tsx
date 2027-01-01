import type { ReactNode } from "react";
import { settings } from "@elite-cloak-room/config";
import { BookingSetupProvider } from "@/app/book/_flow/config-context";
import { bookingConfig, type BookingConfig } from "@/app/book/_flow/config";
import { bookingText } from "@/content/booking";
import { calculatorItems } from "@/content/pricing";
import type { BookingView } from "@/lib/api/booking-api";

/* Bookings as the API answers them, and the setup of app/book/layout.tsx, for the flow's tests. */

export const bookingId = "3f2b8c1e-0000-4000-8000-00000000b001";
export const otherBookingId = "3f2b8c1e-0000-4000-8000-00000000b002";

const included = settings.plans.basic.includes.map(({ item, quantity }) => ({
  itemId: item,
  source: "PLAN_INCLUDED" as const,
  quantity,
}));

export function draft(overrides: Partial<BookingView> = {}): BookingView {
  const addOns = overrides.addOns ?? {};
  return {
    id: bookingId,
    reference: "ECR-7K3M9QXD",
    version: 1,
    status: "DRAFT",
    plan: "BASIC",
    locationId: "lpu",
    draftStep: 1,
    storageDays: settings.storage.includedDays,
    includedUntil: null,
    extraWeeks: 0,
    packing: false,
    whatsappUpdates: false,
    customerNote: null,
    items: [
      ...included,
      ...Object.entries(addOns).map(([itemId, quantity]) => ({
        itemId,
        source: "ADD_ON" as const,
        quantity,
      })),
    ],
    addOns,
    pickup: null,
    return: null,
    priceLines: [],
    subtotalPaise: null,
    discountPaise: null,
    totalPaise: null,
    currency: "INR",
    quoteExpiresAt: null,
    payment: null,
    createdAt: "2027-01-01T08:00:00Z",
    updatedAt: "2027-01-01T08:00:00Z",
    confirmedAt: null,
    cancelledAt: null,
    ...overrides,
  };
}

/** A booking the API has priced: AWAITING_PAYMENT with its lines (Basic + a cycle). */
export function priced(overrides: Partial<BookingView> = {}): BookingView {
  return draft({
    status: "AWAITING_PAYMENT",
    draftStep: 5,
    addOns: { cycle: 1 },
    pickup: {
      kind: "PICKUP",
      date: "2027-05-15",
      slotId: "midday",
      start: "11:00",
      end: "13:00",
      status: "SCHEDULED",
      addressId: "3f2b8c1e-0000-4000-8000-00000000a001",
      address: {
        kind: "HOSTEL",
        locationId: "lpu",
        hostel: "BH-4",
        room: "512",
        house: null,
        street: null,
        landmark: null,
        city: null,
        state: null,
        pinCode: null,
      },
    },
    includedUntil: "2027-07-13",
    priceLines: [
      { kind: "PLAN", label: "Basic Plan · 60 days", quantity: 1, unitPaise: 55900, amountPaise: 55900 },
      { kind: "ADD_ON", label: "Cycle × 1", quantity: 1, unitPaise: 29900, amountPaise: 29900 },
      { kind: "VISITS", label: "Pick-up & drop-off · Free", quantity: 1, unitPaise: 0, amountPaise: 0 },
    ],
    subtotalPaise: 85800,
    discountPaise: 0,
    // A server total that the estimate could never give, so a test can tell them apart.
    totalPaise: 85700,
    quoteExpiresAt: "2027-01-01T10:30:00Z",
    ...overrides,
  });
}

export function testConfig(overrides: Partial<BookingConfig> = {}): BookingConfig {
  return { ...bookingConfig(settings, calculatorItems, false), ...overrides };
}

export function WithSetup({
  children,
  config = testConfig(),
}: {
  children: ReactNode;
  config?: BookingConfig;
}) {
  return (
    <BookingSetupProvider config={config} text={bookingText}>
      {children}
    </BookingSetupProvider>
  );
}

/** Keys of a request body that would carry an amount. None may ever be sent. */
export function priceKeysIn(body: unknown): string[] {
  const found: string[] = [];
  const walk = (value: unknown) => {
    if (typeof value !== "object" || value === null) return;
    for (const [key, inner] of Object.entries(value)) {
      if (/paise|price|total|amount|discount|subtotal/i.test(key)) found.push(key);
      walk(inner);
    }
  };
  walk(body);
  return found;
}
