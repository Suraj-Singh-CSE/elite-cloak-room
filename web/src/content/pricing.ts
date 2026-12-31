import { formatRupees, settings } from "@elite-cloak-room/config";
import type { FaqItem } from "@/components/sections/faq-accordion";
import type { FeatureCardProps } from "@/components/sections/feature-card";
import type { PlanCardProps } from "@/components/sections/plan-card";
import type { IconName } from "@/components/ui/icon";
import { routes } from "@/lib/routes";

/*
 * Text of the Pricing page. Every price and rule comes from packages/config. Import this module in
 * server components only.
 */

const { basic, group, custom } = settings.plans;
const { features } = settings;
const days = settings.storage.includedDays;
const freeDays = settings.visits.freeFromDaysAhead;
const extraWeek = formatRupees(settings.storage.extraWeekPaise);
const earlyBird = settings.discounts.earlyBird;
const standardItem = formatRupees(settings.itemPrices.standardPaise);

/** Shown beside an offer or option whose feature switch is off. */
export const comingSoon = "Coming soon";

export const pricingMetadata = {
  title: "Pricing",
  description: `Simple, student-friendly plans: ${days} days of storage included, with free pick-up and drop-off when you book ${freeDays}+ days ahead.`,
};

export const pricingHero = {
  eyebrow: "Pricing",
  /** The part after it is coral. */
  title: "Simple, student-friendly ",
  titleHighlight: "pricing",
  lead: `${days} days of storage included. Free pick-up and drop-off when you book ${freeDays}+ days ahead. No hidden charges.`,
};

export const earlyBirdBanner = {
  text: `Early-bird: book ${earlyBird.fromDaysAhead}+ days before semester end and save ${earlyBird.percent}%`,
  available: features.earlyBird,
};

/**
 * Wording for the items of a plan. The names come from the settings file; this only adds what
 * the design writes differently: plurals, short names and a hint in the calculator.
 */
const itemWording: Record<
  string,
  { plural: string; short: string; shortPlural: string; label?: string; hint?: string }
> = {
  mattress: {
    plural: "mattresses",
    short: "mattress",
    shortPlural: "mattresses",
    hint: "Single or double",
  },
  pillow: { plural: "pillows", short: "pillow", shortPlural: "pillows", label: "Pillows" },
  "medium-box": {
    plural: "medium boxes",
    short: "box",
    shortPlural: "boxes",
    hint: "Books, utensils, clothes",
  },
  "trolley-bag": {
    plural: "trolleys / bags",
    short: "bag",
    shortPlural: "bags",
    hint: "Suitcase or duffel",
  },
  bucket: {
    plural: "buckets",
    short: "bucket",
    shortPlural: "buckets",
    hint: "With small items inside",
  },
  cooler: { plural: "coolers", short: "cooler", shortPlural: "coolers" },
  cycle: { plural: "cycles", short: "cycle", shortPlural: "cycles" },
};

function itemName(id: string): string {
  return settings.items.find((item) => item.id === id)?.name ?? id;
}

/** "1 mattress", "Up to 2 pillows": the Basic plan's items, as on its card. */
function basicIncludes(): string[] {
  return basic.includes.map(({ item, quantity }) =>
    quantity === 1
      ? `1 ${itemName(item).toLowerCase()}`
      : `Up to ${quantity} ${itemWording[item]?.plural ?? itemName(item).toLowerCase()}`,
  );
}

const groupSavingPercent = Math.floor((1 - group.pricePerPersonPaise / basic.pricePaise) * 100);
const groupSize = `${group.minPeople}–${group.maxPeople}`;
const freeVisits = `Free pick-up & drop-off (${freeDays}+ days ahead)`;

export const plans: PlanCardProps[] = [
  {
    featured: true,
    name: `${basic.name} Plan`,
    badge: "Most popular",
    tagline: "Everything a hostel room needs",
    pricePaise: basic.pricePaise,
    priceUnit: `/ ${days} days`,
    features: [...basicIncludes(), freeVisits],
    action: { label: `Choose ${basic.name}`, href: routes.book },
  },
  {
    name: `${group.name} Plan`,
    badge: `Save ${groupSavingPercent}%`,
    tagline: `${basic.name} for ${groupSize} roommates, same room`,
    pricePaise: group.pricePerPersonPaise,
    priceUnit: "/ person",
    features: [
      `Full ${basic.name} bundle each`,
      "One pick-up for the room",
      "Separate drop-off dates",
      "Everyone pays their own share",
    ],
    action: features.groupBooking
      ? { label: "Book with roommates", href: routes.book }
      : { label: comingSoon },
  },
  {
    name: `${custom.name} Plan`,
    badge: "Flexible",
    tagline: "Pick exactly what you store",
    pricePaise: settings.itemPrices.standardPaise,
    pricePrefix: "From",
    priceUnit: "/ item",
    features: [
      "Choose item by item",
      "Bulky items (cooler, cycle) supported",
      "Live total as you add",
      "Add packing service",
    ],
    action: features.customPlan
      ? { label: "Build my plan", href: routes.book }
      : { label: comingSoon },
    actionVariant: "outline",
  },
];

/** A cell of the compare table: text, a tick (with optional text), or "not included". */
export type CompareCell = string | { check: true; text?: string } | { none: true };

export type CompareColumn = { id: string; name: string; available: boolean };

export const compareTable = {
  title: "Which plan",
  titleRest: " is right for me?",
  /** For screen readers: the table's caption. */
  caption: "What each plan includes",
  columns: [
    { id: "basic", name: basic.name, available: true },
    { id: "group", name: group.name, available: features.groupBooking },
    { id: "custom", name: custom.name, available: features.customPlan },
  ] satisfies CompareColumn[],
  rows: [
    {
      label: "Best for",
      cells: [
        "One student, a full hostel room",
        `${groupSize} roommates in the same room`,
        "Fewer or different items",
      ],
    },
    {
      label: "Price",
      cells: [
        `${formatRupees(basic.pricePaise)} / ${days} days`,
        `${formatRupees(group.pricePerPersonPaise)} / person`,
        `From ${standardItem} / item`,
      ],
    },
    {
      // The items of the Basic plan; a test checks that this list still matches the settings file.
      label: "Mattress, pillows, box, bag, bucket",
      cells: [{ check: true }, { check: true, text: "for each person" }, "Pick what you need"],
    },
    { label: freeVisits, cells: [{ check: true }, { check: true }, { check: true }] },
    {
      label: "One pick-up for the whole room",
      cells: [{ none: true }, { check: true }, { none: true }],
    },
    { label: "Separate drop-off dates", cells: [{ none: true }, { check: true }, { none: true }] },
    { label: "Bulky items (cooler, cycle)", cells: ["Add-on", "Add-on", { check: true }] },
    { label: "Packing service", cells: ["Add-on", "Add-on", "Add-on"] },
  ] satisfies { label: string; cells: CompareCell[] }[],
};

export type AddOn = {
  id: string;
  icon: IconName;
  title: string;
  price: string;
  description: string;
  available: boolean;
};

export const addOnsSection = {
  title: "Add",
  titleRest: "-ons",
  subtitle: "Add what you need on top of any plan.",
};

export const addOns: AddOn[] = [
  {
    id: "extra-item",
    icon: "package",
    title: "Extra box / bag",
    price: standardItem,
    description: "Each extra medium box or bag",
    available: true,
  },
  {
    id: "bulky-item",
    icon: "truck",
    title: "Cooler / bulky item",
    price: formatRupees(settings.itemPrices.bulkyPaise),
    description: "Cooler, cycle or similar",
    available: true,
  },
  {
    id: "packing",
    icon: "shield",
    title: "Packing service",
    price: formatRupees(settings.packing.pricePaise),
    description: "We pack and seal your items",
    available: features.packing,
  },
  {
    id: "same-day",
    icon: "zap",
    title: "Same-day pick-up or drop-off",
    price: formatRupees(settings.visits.sameDayPaise),
    description: "When booked for today",
    available: features.sameDay,
  },
  {
    id: "extend",
    icon: "clock",
    title: "Extend storage",
    price: `${extraWeek} / week`,
    description: `Need more than ${days} days`,
    available: true,
  },
];

export const calculatorSection = {
  title: "Price",
  titleRest: " calculator",
  subtitle: "Add your items to see an estimate. The final price is shown at checkout.",
};

/**
 * Words of the calculator, ready to pass to it: plain strings only, because the calculator runs in
 * the browser. It adds the amounts of its estimate itself.
 */
export const calculatorText = {
  itemsTitle: "Your items",
  timingTitle: "Pick-up timing",
  timingFree: `${freeDays}+ days ahead · Free`,
  timingSameDay: `Same day · +${formatRupees(settings.visits.sameDayPaise)}`,
  sameDayComingSoon: `Same-day pick-up is ${comingSoon.toLowerCase()}.`,
  extraWeeksTitle: "Extra storage weeks",
  extraWeeksHint: `${days} days included · ${extraWeek} per extra week`,
  packingTitle: "Packing service",
  packingHint: `We pack and seal your items · ${formatRupees(settings.packing.pricePaise)}`,
  comingSoon,
  estimateTitle: "Your estimate",
  bestPlanPrefix: "Best plan for you: ",
  planLineSuffix: ` plan · ${days} days`,
  included: "Included",
  extraPrefix: "Extra",
  visitFree: `Pick-up & drop-off (${freeDays}+ days ahead)`,
  visitSameDay: "Same-day pick-up",
  free: "Free",
  extraWeeks: "Extra weeks",
  packing: "Packing service",
  total: "Estimated total",
  savingsPrefix: "You save ",
  savingsSuffix: " compared with item-by-item pricing.",
  bookPrefix: "Book with ",
  footnote: "Final price is confirmed at checkout.",
  noItems: "Add an item to see an estimate.",
  needsCustom: `These items need the ${custom.name} plan, which is ${comingSoon.toLowerCase()}.`,
  addOne: "Add one",
  removeOne: "Remove one",
  planNames: { basic: basic.name, custom: custom.name },
};

export type CalculatorText = typeof calculatorText;

export type CalculatorItemLabel = {
  name: string;
  hint: string;
  short: string;
  shortPlural: string;
};

/** Name and hint of each item in the calculator, by item id. */
export const calculatorItems: Record<string, CalculatorItemLabel> = Object.fromEntries(
  settings.items.map((item) => {
    const wording = itemWording[item.id];
    const included = basic.includes.find((entry) => entry.item === item.id)?.quantity ?? 0;
    const hint =
      wording?.hint ??
      (item.size === "bulky"
        ? "Bulky item"
        : included > 1
          ? `Up to ${included} in ${basic.name}`
          : "");
    const short = wording?.short ?? item.name.toLowerCase();
    return [
      item.id,
      {
        name: wording?.label ?? item.name,
        hint,
        short,
        shortPlural: wording?.shortPlural ?? `${short}s`,
      },
    ];
  }),
);

export const offersSection = { title: "Ways to", titleRest: " save" };

export const offers: (Pick<FeatureCardProps, "icon" | "title" | "description"> & {
  available: boolean;
})[] = [
  {
    icon: "clock",
    title: `Early-bird · save ${earlyBird.percent}%`,
    description: `Book ${earlyBird.fromDaysAhead}+ days before your semester ends and get ${earlyBird.percent}% off.`,
    available: features.earlyBird,
  },
  {
    icon: "users",
    title: `Roommates · save ${groupSavingPercent}%`,
    description: `Book together as a group — ${formatRupees(group.pricePerPersonPaise)} per person instead of ${formatRupees(basic.pricePaise)}.`,
    available: features.groupBooking,
  },
  {
    icon: "gift",
    title: "Refer a friend",
    description: "Share your referral code. When a friend books, you both get a discount.",
    available: features.referral,
  },
];

export const faqSection = { title: "Pricing", titleRest: " FAQs" };

const { maxExtraWeeks, reminderDaysBeforeEnd } = settings.storage;

export const pricingFaq: FaqItem[] = [
  {
    id: "included",
    question: `What's included in the ${days} days?`,
    answer: `Storage of your items in our secure warehouse for ${days} days, plus free pick-up from your hostel and drop-off when you book ${freeDays}+ days ahead.`,
  },
  {
    id: "longer",
    question: "What if I need storage for longer?",
    answer: `Extend week by week for ${extraWeek} a week, up to ${maxExtraWeeks} extra weeks. We remind you ${reminderDaysBeforeEnd} days before your storage ends.`,
  },
  {
    id: "free-visits",
    question: "Is pick-up and drop-off really free?",
    answer: `Yes, when you book your slot at least ${freeDays} days ahead.`,
  },
  {
    id: "pay",
    question: "When do I pay?",
    answer: "When you book. The final price is shown at checkout.",
  },
  {
    id: "refund",
    question: "Can I cancel or get a refund?",
    answer:
      "Yes. What you get back depends on when you cancel; our Refund & Cancellation policy has the details.",
  },
];

/** The refund answer links to the policy page. */
export const refundPolicyLink = {
  label: "Read the Refund & Cancellation policy",
  href: routes.refundPolicy,
};
