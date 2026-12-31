import { formatRupees, settings } from "@elite-cloak-room/config";
import type { FaqItem } from "@/components/sections/faq-accordion";
import type { FeatureCardProps } from "@/components/sections/feature-card";
import { routes } from "@/lib/routes";

/*
 * Text of the "How it works" page. Every price and rule comes from packages/config. Import this
 * module in server components only.
 */

const { features } = settings;
const { basic, group, custom } = settings.plans;
const days = settings.storage.includedDays;
const freeDays = settings.visits.freeFromDaysAhead;
const extraWeek = formatRupees(settings.storage.extraWeekPaise);
const { maxExtraWeeks, reminderDaysBeforeEnd } = settings.storage;

export const howItWorksMetadata = {
  title: "How it works",
  description: `From your hostel room to our warehouse and back in 4 simple steps: book online, we pick up, we store your things for ${days} days and bring them back.`,
};

export const howItWorksHero = {
  eyebrow: "How it works",
  /** The middle part is coral. */
  titleStart: "How ",
  titleHighlight: settings.business.name,
  titleEnd: " works",
  lead: "From your hostel room to our warehouse and back — in 4 simple steps.",
};

/** "Choose Basic, Group or Custom", or which plans are still to come while a switch is off. */
function choosePlan(): string {
  const plans = [
    { name: basic.name, available: true },
    { name: group.name, available: features.groupBooking },
    { name: custom.name, available: features.customPlan },
  ];
  const open = plans.filter((plan) => plan.available).map((plan) => plan.name);
  const later = plans.filter((plan) => !plan.available).map((plan) => plan.name);
  if (later.length === 0) return `Choose ${open.slice(0, -1).join(", ")} or ${open.at(-1)}`;
  return `Choose ${open.join(", ")} — ${later.join(" and ")} coming soon`;
}

export type StepText = {
  id: string;
  title: string;
  description: string;
  points: string[];
  /** Describes the illustration that goes with the step, for its alt text. */
  illustration: string;
};

export const steps: StepText[] = [
  {
    id: "book",
    title: "Book online",
    description:
      "Choose a plan, add your items and pick a pick-up date and time slot — right from your phone or laptop.",
    points: [choosePlan(), "Pick a date and a time slot", "Pay securely online"],
    illustration: "A student booking a pick-up on their phone, with boxes and a bag beside them",
  },
  {
    id: "pick-up",
    title: "We pick up",
    description: "Our team comes to your hostel in your chosen slot and collects everything.",
    points: [
      "We check your items against your list",
      "Every item is photographed and QR-tagged",
      "You get a pick-up receipt on WhatsApp",
    ],
    illustration: "Our team loading bags and boxes into a pick-up truck",
  },
  {
    id: "store",
    title: "Store safely",
    description: `Your things stay in our secure warehouse for ${days} days.`,
    points: [
      "Track your storage status in your dashboard",
      `Extend anytime for ${extraWeek} per week`,
      `Reminder ${reminderDaysBeforeEnd} days before storage ends`,
    ],
    illustration: "A team member moving boxes on a trolley in the warehouse",
  },
  {
    id: "drop-off",
    title: "Drop-off",
    description: "Pick your return date and we deliver everything back to your hostel.",
    points: [
      "Choose a drop-off date and slot",
      "Share the OTP at handover",
      "Check your items against your list",
    ],
    illustration: "A delivery rider bringing a parcel back to the hostel",
  },
];

/** Shown in place of each illustration until the artwork is licensed for this repository. */
export const illustrationPlaceholder = "Illustration";

export const whatWeStore = {
  title: "What we",
  titleRest: " store",
  stored: {
    title: "We store",
    items: [
      "Mattress & pillows",
      "Boxes with books, clothes & utensils",
      "Trolley bags & suitcases",
      "Buckets with small items",
      "Coolers & cycles (bulky add-on)",
    ],
  },
  notStored: {
    title: "We don't store",
    items: [
      "Cash, jewellery & valuables",
      "Food & anything perishable",
      "Liquids, gas or flammable items",
      "Medicines & important documents",
      "Anything illegal or dangerous",
    ],
  },
  policyLink: {
    label: "See the full list in our Items we can't store policy →",
    href: routes.itemsWeCantStore,
  },
};

export const safety = {
  title: "How we keep",
  titleRest: " your things safe",
  cards: [
    {
      icon: "camera",
      title: "Photos at pick-up",
      description: "Every item is photographed when we collect it.",
    },
    {
      icon: "qr",
      title: "QR tag on every item",
      description: "Each item gets a unique tag, so nothing gets mixed up.",
    },
    {
      icon: "shield",
      title: "Secure warehouse",
      description: "Locked, monitored storage for the whole break.",
    },
    {
      icon: "receipt",
      title: "Damage cover",
      description: "If something is damaged in our care, we make it right.",
    },
  ] satisfies Pick<FeatureCardProps, "icon" | "title" | "description">[],
};

export const timeline = {
  title: "A typical",
  titleRest: " timeline",
  /**
   * The example in the design: booked on 10 May, picked up 5 days later. The storage and drop-off
   * dates follow from the days included in the settings file.
   */
  example: { bookedOn: { month: 5, day: 10 }, daysToPickUp: 5, includedDays: days },
  labels: {
    book: "Book online",
    pickUp: "Pick-up from hostel",
    stored: `Stored safely · ${days} days`,
    dropOff: "Drop-off at hostel",
  },
  note: "Example dates only — choose your own pick-up and drop-off dates when you book.",
};

export const faqSection = {
  title: "Frequently asked",
  titleRest: " questions",
  topicsLabel: "Question topics",
  supportLink: { label: "Still have questions? Contact support →", href: routes.support },
};

export type FaqTopic = { id: string; label: string; items: FaqItem[] };

const { min: refundMin, max: refundMax } = settings.cancellation.refundWorkingDays;

export const faqTopics: FaqTopic[] = [
  {
    id: "booking",
    label: "Booking",
    items: [
      {
        id: "how-to-book",
        question: "How do I book a pick-up?",
        answer:
          "Choose a plan, add your items, pick a date and time slot, and pay online. You'll get a confirmation on WhatsApp and email.",
      },
      {
        id: "how-early",
        question: "How early should I book?",
        answer: features.earlyBird
          ? `At least ${freeDays} days ahead, so pick-up is free. Book ${settings.discounts.earlyBird.fromDaysAhead}+ days before your semester ends and you also save ${settings.discounts.earlyBird.percent}%.`
          : `At least ${freeDays} days ahead, so pick-up is free.`,
      },
      {
        id: "change-date",
        question: "Can I change my pick-up date?",
        answer: `Yes. You can change your slot free of charge up to ${settings.visits.freeRescheduleHours} hours before it starts.`,
      },
      {
        id: "roommates",
        question: "Can I book for my roommates too?",
        answer: features.groupBooking
          ? `Yes. With the ${group.name} plan, ${group.minPeople} to ${group.maxPeople} roommates share one pick-up and each pays ${formatRupees(group.pricePerPersonPaise)}.`
          : `Booking together for ${group.minPeople} to ${group.maxPeople} roommates is coming soon. Until then, each roommate books their own ${basic.name} plan.`,
      },
    ],
  },
  {
    id: "pick-up",
    label: "Pick-up",
    items: [
      {
        id: "at-pick-up",
        question: "What happens at pick-up?",
        answer:
          "Our team checks your items against your list, photographs them and puts a QR tag on each one. You get a pick-up receipt on WhatsApp.",
      },
      {
        id: "packing",
        question: "Do I need to pack my things?",
        answer: features.packing
          ? `Yes, or add our packing service for ${formatRupees(settings.packing.pricePaise)} and we pack and seal them for you.`
          : "Yes, please pack your things in boxes and bags before your slot.",
      },
    ],
  },
  {
    id: "storage",
    label: "Storage",
    items: [
      {
        id: "how-long",
        question: "How long can I store my things?",
        answer: `${days} days are included. You can extend week by week for ${extraWeek} a week, up to ${maxExtraWeeks} extra weeks.`,
      },
      {
        id: "safe",
        question: "How do I know my things are safe?",
        answer:
          "Every item is photographed and QR-tagged at pick-up and kept in a locked, monitored warehouse. You can check its status in your dashboard.",
      },
      {
        id: "not-stored",
        question: "What can't I store?",
        answer:
          "Cash, jewellery and valuables, food, liquids, gas or flammable items, medicines and important documents, and anything illegal or dangerous.",
      },
    ],
  },
  {
    id: "payment",
    label: "Payment",
    items: [
      {
        id: "when-pay",
        question: "When do I pay?",
        answer: "When you book. The final price is shown at checkout.",
      },
      {
        id: "hidden-charges",
        question: "Are there any hidden charges?",
        answer: settings.tax.includedInPrices
          ? "No. Prices include taxes, and extra weeks or add-ons are charged only if you choose them."
          : "No. Extra weeks or add-ons are charged only if you choose them.",
      },
      {
        id: "refund",
        question: "How long does a refund take?",
        answer: `A refund reaches you in ${refundMin}–${refundMax} working days. Our Refund & Cancellation policy explains what is refunded.`,
      },
    ],
  },
  {
    id: "drop-off",
    label: "Drop-off",
    items: [
      {
        id: "book-drop-off",
        question: "How do I book my drop-off?",
        answer: `Choose a drop-off date and slot from your dashboard. It's free when you book ${freeDays}+ days ahead.`,
      },
      {
        id: "at-drop-off",
        question: "What happens at drop-off?",
        answer: "Share the OTP with our team at handover, then check your items against your list.",
      },
      {
        id: "not-back",
        question: "What if I'm not back when my storage ends?",
        answer: `We remind you ${reminderDaysBeforeEnd} days before it ends. Extend week by week for ${extraWeek} a week.`,
      },
    ],
  },
];

export const howItWorksCta = {
  titleStart: "Ready to go home ",
  titleHighlight: "light",
  titleEnd: "?",
  text: `Book your pick-up in a few minutes. Plans from ${formatRupees(basic.pricePaise)} for ${days} days.`,
  action: { label: "Book Now", href: routes.book },
};
