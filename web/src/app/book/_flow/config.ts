import type { Settings } from "@elite-cloak-room/config";
import { toContactDetail, whatsappLink } from "@/lib/contact-links";
import { calculatorRules } from "@/app/(site)/pricing/_parts/calculator-rules";
import type { CalculatorRules } from "@/app/(site)/pricing/_parts/estimate";

/*
 * The few settings the booking flow needs, worked out on the server (app/book/layout.tsx) and passed
 * to the flow in the browser, so the browser never gets the whole settings file. Display only: every
 * amount here is for showing and for the estimate; the API works out what is charged.
 */

export type BookingItemConfig = {
  id: string;
  /** The name in settings.json: "Pillow", "Medium box". Lines of the summary use it. */
  name: string;
  /** The title of its row in "Included in Basic" (C2): "Pillows". */
  label: string;
  /** The title of its row in "Add-ons" (C2): "Extra medium box", "Cycle". */
  addOnLabel: string;
  /** The grey line under the name in "Included in Basic": "Single or double". */
  hint: string;
  size: "standard" | "bulky";
  canBeAddOn: boolean;
  /** How many the Basic plan includes; 0 if none. */
  includedInBasic: number;
  /** The price of one more, for "₹149 each". */
  unitPaise: number;
};

export type BookingConfig = {
  /** The live location new bookings are made for ("lpu"). */
  locationId: string;
  locationName: string;
  /** "Phagwara", for "LPU Campus, Phagwara" (C3, D15). */
  locationCity: string;
  items: BookingItemConfig[];
  plans: {
    basic: { available: true };
    group: { available: boolean };
    custom: { available: boolean };
  };
  packing: { available: boolean; pricePaise: number };
  storageDays: number;
  /** Highest quantity of one add-on (the API's limit). */
  maxAddOnQuantity: number;
  /** Longest note for the team (the API's limit). */
  noteMaxLength: number;
  /** For the estimate of the summary card, with the Custom plan always off. */
  calculatorRules: CalculatorRules;
  /** "Need help?": a wa.me link, or null while the number is not known. */
  whatsappHref: string | null;
  /**
   * The rules that C3 and C4 explain next to their calendars (part 3.6). Display only: the
   * availability API decides which dates can be booked, and the server prices them at step 5.
   */
  visitRules: VisitRules;
};

export type VisitRules = {
  /** Pick-up and drop-off are free from this many days ahead. */
  freeFromDaysAhead: number;
  /** Same-day visits, while `features.sameDay` is on. */
  sameDay: { available: boolean; pricePaise: number };
  /** The early-bird discount of a pick-up, while `features.earlyBird` is on. */
  earlyBird: { available: boolean; percent: number; fromDaysAhead: number };
  extraWeekPaise: number;
  maxExtraWeeks: number;
  /** "We'll remind you 7 days before your storage ends." */
  reminderDaysBeforeEnd: number;
};

/** Limits of the booking API (backend/README.md, "The fields of a change"). */
export const maxAddOnQuantity = 20;
export const noteMaxLength = 500;

/** The hints of C2, where the pricing page's calculator says something else. */
function itemHint(name: string, included: number, hint: string | undefined): string {
  if (included > 1) return `Up to ${included} included`;
  return hint ?? name;
}

export function bookingConfig(
  settings: Settings,
  wording: Readonly<Record<string, { name: string; hint: string }>>,
  whatsappConfirmed: boolean,
): BookingConfig {
  const location = settings.locations.find(({ status }) => status === "live");
  if (!location) throw new Error("settings.json has no live location: the booking flow needs one");
  const included = new Map(settings.plans.basic.includes.map(({ item, quantity }) => [item, quantity]));
  const rules = calculatorRules(settings);

  return {
    locationId: location.id,
    locationName: location.name,
    locationCity: location.city,
    items: settings.items.map(({ id, name, size, canBeAddOn }) => {
      const words = wording[id];
      const count = included.get(id) ?? 0;
      return {
        id,
        name,
        label: words?.name ?? name,
        // More of an item the plan already has is an extra one, as the design's "Extra box / bag".
        addOnLabel: count > 0 ? `Extra ${name.toLowerCase()}` : name,
        hint: itemHint(name, count, words?.hint || undefined),
        size,
        canBeAddOn,
        includedInBasic: count,
        unitPaise:
          size === "bulky" ? settings.itemPrices.bulkyPaise : settings.itemPrices.standardPaise,
      };
    }),
    plans: {
      basic: { available: true },
      // Phase 3b. The API refuses them too (plan-not-available).
      group: { available: false },
      custom: { available: false },
    },
    packing: { available: settings.features.packing, pricePaise: settings.packing.pricePaise },
    storageDays: settings.storage.includedDays,
    maxAddOnQuantity,
    noteMaxLength,
    calculatorRules: { ...rules, customPlanAvailable: false },
    whatsappHref:
      whatsappLink(toContactDetail(settings.contact.whatsapp, whatsappConfirmed)) ?? null,
    visitRules: {
      freeFromDaysAhead: settings.visits.freeFromDaysAhead,
      sameDay: { available: settings.features.sameDay, pricePaise: settings.visits.sameDayPaise },
      earlyBird: {
        available: settings.features.earlyBird,
        percent: settings.discounts.earlyBird.percent,
        fromDaysAhead: settings.discounts.earlyBird.fromDaysAhead,
      },
      extraWeekPaise: settings.storage.extraWeekPaise,
      maxExtraWeeks: settings.storage.maxExtraWeeks,
      reminderDaysBeforeEnd: settings.storage.reminderDaysBeforeEnd,
    },
  };
}
