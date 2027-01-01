import { formatRupees, settings } from "@elite-cloak-room/config";
import { bookingPayText } from "./booking-pay";
import { comingSoon } from "./pricing";

/*
 * Text of the booking flow (C1–C5, C9). Prices and rules come from packages/config. Import this
 * module in server components only: app/book/layout.tsx passes `bookingText` to the flow, which runs
 * in the browser, so it holds plain strings only. `{name}` marks a value that the flow fills in with
 * `fill` (components/booking/fill.ts).
 */

const { basic, group, custom } = settings.plans;
const days = settings.storage.includedDays;
const freeDays = settings.visits.freeFromDaysAhead;

export const bookingMetadata = {
  title: "Book a pick-up",
  description: "Choose your plan, items, pick-up and storage, then pay securely.",
};

const groupSavingPercent = Math.floor((1 - group.pricePerPersonPaise / basic.pricePaise) * 100);

export const bookingText = {
  brand: settings.business.name,
  needHelp: "Need help?",
  whatsapp: "WhatsApp",
  stepperLabel: "Booking steps",
  /** The stepper labels of C1–C5, by step. */
  steps: { 1: "Plan", 2: "Items", 3: "Pick-up", 4: "Storage", 5: "Pay" },
  stepOf: "Step {step} of {total}",
  completed: "completed",
  current: "current step",
  comingSoon,
  /** Step 5, the payment states and the confirmation (part 3.7): content/booking-pay.ts. */
  pay: bookingPayText,

  // C1 · Step 1
  planTitle: "Choose your plan",
  planLead: `Every plan includes ${days} days of storage and free pick-up & drop-off when you book ${freeDays}+ days ahead.`,
  planGroupLabel: "Plan",
  plans: {
    basic: {
      name: `${basic.name} Plan`,
      badge: "Most popular",
      tagline: "Everything a hostel room needs",
      price: formatRupees(basic.pricePaise),
      unit: `/ ${days} days`,
    },
    group: {
      name: `${group.name} Plan`,
      badge: `Save ${groupSavingPercent}%`,
      tagline: `For ${group.minPeople}–${group.maxPeople} roommates in the same room`,
      chips: ["Basic bundle for each person", "One pick-up for the room", "Each person pays their share"],
      price: formatRupees(group.pricePerPersonPaise),
      unit: "/ person",
    },
    custom: {
      name: `${custom.name} Plan`,
      badge: "Flexible",
      tagline: "Pick exactly what you store",
      chips: ["Choose item by item", "Bulky items supported", "Live total as you add"],
      price: `From ${formatRupees(settings.itemPrices.standardPaise)}`,
      unit: "/ item",
    },
  },
  /** The chips of the Basic plan: "1 mattress", "Up to 2 pillows". */
  includesOne: "1 {item}",
  includesUpTo: "Up to {count} {items}",
  planNotAvailable: `${comingSoon}: only the ${basic.name} plan can be booked for now.`,
  priceCalculator: "Not sure which plan? Try the price calculator →",

  // C2 · Step 2
  itemsTitle: "Your items & add-ons",
  itemsLead: `Your ${basic.name} bundle is already added. Add anything extra below.`,
  includedTitle: `Included in ${basic.name}`,
  includedBadge: `${formatRupees(basic.pricePaise)} · ${days} days`,
  included: "Included",
  addOnsTitle: "Add-ons",
  addOnsLead: "Optional extras on top of your plan.",
  addOne: "Add one",
  removeOne: "Remove one",
  each: "each",
  bulky: "bulky item",
  packingTitle: "Packing service",
  packingHint: `${formatRupees(settings.packing.pricePaise)} · we pack and seal your items`,
  noteLabel: "Note for our team (optional)",
  notePlaceholder: "e.g. Mattress is double-size, cycle has a lock…",
  noteCount: "{length}/{max}",
  noteTooLong: "Keep the note to {max} characters.",
  backToPlans: "← Back to plans",
  saving: "Saving…",
  saved: "Saved",
  saveFailed: "Not saved.",
  tryAgain: "Try again",

  // Summary card ("Your booking")
  summaryTitle: "Your booking",
  summaryPlan: "Plan",
  summaryPlanLine: `${basic.name} Plan · ${days} days`,
  summaryItems: "Items",
  summaryAddOns: "Add-ons",
  summaryPacking: "Packing service",
  summaryPickup: "Pick-up",
  summaryStorage: "Storage & return",
  summaryEmpty: "—",
  summaryNotSet: "Not chosen yet",
  decideLater: "Drop-off: decide later",
  dropOff: "Drop-off",
  extraWeek: "{weeks} extra week",
  extraWeeks: "{weeks} extra weeks",
  total: "Total",
  free: "Free",
  estimatedTotal: "Estimated total",
  estimateNote: "An estimate. We work out the final price when you review and pay.",
  priceTitle: "Price details",
  continue: "Continue",
  freeVisits: `Free pick-up & drop-off (${freeDays}+ days ahead)`,
  nextStepComingSoon: "The next step is coming soon. Your booking is saved.",
  devPlaceholder: "Step {step} is built in a later part. This placeholder shows in development only.",

  // C9 · States
  checkingLogin: "Checking your login…",
  loading: "Loading your booking…",
  startingBooking: "Getting your booking ready…",
  resumeTitle: "You have an unfinished booking",
  resumeText: "{plan} · {step} step · saved {saved}. Slots are held only once you reach payment.",
  savedJustNow: "just now",
  savedMinutes: "{count} min ago",
  savedHours: "{count} hours ago",
  savedHour: "1 hour ago",
  savedDays: "{count} days ago",
  savedDay: "1 day ago",
  resumeContinue: "Continue",
  startOver: "Start over",
  bookingChanged:
    "This booking was changed in another tab or device. We've loaded the latest version — check it before you continue.",
  dismiss: "Dismiss",
  networkTitle: "We couldn't reach our server",
  errorTitle: "Something went wrong",
  notFoundTitle: "We couldn't find this booking",
  notFoundText: "It may have been removed, or it belongs to another account.",
  startNewBooking: "Start a new booking",
  tooManyDraftsTitle: "You have too many unfinished bookings",
  tooManyDraftsText:
    "You can have up to 3 bookings that are not paid yet. Finish or cancel one of them, then start a new one.",
  openBookingsTitle: "Your unfinished bookings",
  openBooking: "Open",
  waitingTitle: "This booking is waiting for payment",
  waitingText: "Its price is ready. Paying online comes in the next update of this page.",
  confirmedTitle: "This booking is confirmed",
  confirmedText: "We'll see you at pick-up. Your bookings list comes with the dashboard.",
  closedTitle: {
    CANCELLED: "This booking was cancelled",
    EXPIRED: "This booking has expired",
  },
  closedText: "It can't be changed any more. Start a new booking whenever you're ready.",
  bookingReference: "Booking ID",
};

export type BookingText = typeof bookingText;
