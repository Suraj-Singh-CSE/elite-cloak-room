import type { Step } from "@/components/sections/step-list";

/*
 * Text of the home page ("Landing — final (v2)" in Figma). Prices, plan contents, places and
 * contact details are not written here: the page takes them from packages/config.
 */

export const landingMetadata = {
  description:
    "Student luggage pick-up, storage and drop-off at LPU. Book a pick-up from your hostel, we store your things safely over the break and bring them back when you return.",
};

export const landingHero = {
  /** The page's only <h1>. The coral part is in `highlight`. */
  title: { before: "Quick & Reliable", highlight: "Cloak Room", after: "Solution." },
  intro: "Why lug it all? Store your bags with us and explore with ease!",
  text: "Travel with confidence knowing your luggage is securely stored with us. Focus on your adventures, we'll handle the rest.",
  primaryAction: "Book Now",
  secondaryAction: "See Pricing",
  illustrationLabel: "Illustration: student on a scooter delivering luggage",
};

export type ServiceText = {
  id: "cloak-room" | "pick-up" | "packaging";
  title: string;
  description: string;
};

export const landingServices = {
  /** The bold part comes first. */
  title: { bold: "Services", rest: "We Offer" },
  items: [
    {
      id: "cloak-room",
      title: "Cloak Room Solution",
      description:
        "Discover the best-priced, securest luggage storage at Elite Cloak Room. Schedule your pick-up, enjoy unmatched safety for your belongings, and relax knowing you've chosen the top service in the market.",
    },
    {
      id: "pick-up",
      title: "Pick-Up & Drop-Off",
      description:
        "Experience seamless pick-up and drop-off services with Elite Cloak Room. We collect your luggage from your location, store it securely, and return it to you from our warehouse at your convenience.",
    },
    {
      id: "packaging",
      title: "Packaging Solutions",
      description:
        "Elite Cloak Room offers top-notch packaging solutions, ensuring your luggage is securely wrapped and damage-proofed at unbeatable prices before being stored in our warehouse.",
    },
  ] satisfies ServiceText[],
  /** Shown instead of the packaging text while the packing switch in the settings is off. */
  packagingComingSoon:
    "Packing help is on its way: soon we will wrap and damage-proof your luggage before it is stored in our warehouse.",
  comingSoonBadge: "Coming soon",
  action: "See Pricing",
};

export type LandingStepId = "book" | "pick-up" | "store" | "drop-off";

export const landingSteps = {
  title: { bold: "Operation", rest: "Mode" },
  /** Illustrations are added by the page, by step id. */
  steps: [
    {
      id: "book",
      title: "Book",
      description:
        "Choose your plan, list your items and pick a pick-up date on our website. You get an instant confirmation with your booking details.",
    },
    {
      id: "pick-up",
      title: "Pick-Up",
      description:
        "Experience a smooth pick-up process with us. Our team will visit your specified location at the scheduled time, where you simply hand over your luggage to us—it's that easy!",
    },
    {
      id: "store",
      title: "Store Safely",
      description:
        "Every item is photographed, QR-tagged and kept in our secure warehouse for the whole break. Need more time? You can extend your storage anytime.",
    },
    {
      id: "drop-off",
      title: "Drop-Off",
      description:
        "When you're back, we deliver everything to your hostel on your chosen date, checked against your item list so nothing is missing.",
    },
  ] satisfies (Omit<Step, "media" | "id"> & { id: LandingStepId })[],
  illustrationLabels: {
    book: "Illustration: student booking on a phone",
    "pick-up": "Illustration: luggage loaded onto a pick-up truck",
    store: "Illustration: luggage stored on warehouse shelves",
    "drop-off": "Illustration: student on a scooter delivering luggage",
  } satisfies Record<LandingStepId, string>,
};

export const landingPricing = {
  title: { bold: "Student-friendly", rest: "Plans" },
  subtitle: (days: number, freeFromDaysAhead: number) =>
    `${days} days of storage included. Free pick-up and drop-off when you book ${freeFromDaysAhead}+ days ahead.`,
  /** Shown only while the early-bird switch is on. */
  earlyBird: (fromDaysAhead: number, percent: number) =>
    `Early-bird: book ${fromDaysAhead}+ days before semester end and save ${percent}%`,
  plans: {
    basic: {
      tagline: "Everything a hostel room needs",
      badge: "Most popular",
      priceUnit: (days: number) => `/ ${days} days`,
      freeVisitsFeature: (freeFromDaysAhead: number) =>
        `Free pick-up & drop-off (${freeFromDaysAhead}+ days ahead)`,
      action: "Choose Basic",
    },
    group: {
      badge: (savingPercent: number) => `Save ${savingPercent}%`,
      tagline: (minPeople: number, maxPeople: number) =>
        `Basic for ${minPeople}–${maxPeople} roommates, same room`,
      priceUnit: "/ person",
      features: [
        "Full Basic bundle each",
        "One pick-up for the room",
        "Separate drop-off dates",
        "Everyone pays their own share",
      ],
      action: "Book with roommates",
    },
    custom: {
      badge: "Flexible",
      tagline: "Pick exactly what you store",
      pricePrefix: "From",
      priceUnit: "/ item",
      features: ["Choose item by item", "Live total as you add"],
      /** Second point, with the bulky items from the settings: "cooler, cycle". */
      bulkyFeature: (itemNames: string) => `Bulky items (${itemNames}) supported`,
      packingFeature: "Add packing service",
      action: "Build my plan",
    },
  },
  /** On a plan whose switch is off: the badge, and a link to the Pricing page instead of booking. */
  comingSoonBadge: "Coming soon",
  comingSoonAction: "See all plans",
  /** The prices are added from the settings. Packing and same day appear only while switched on. */
  addOns: {
    label: "Add-ons",
    extraItem: "extra box/bag",
    bulkyItem: "cooler",
    packing: "packing",
    sameDay: "same-day",
    extraWeek: "extend",
    perWeek: "/week",
  },
};

export const landingPresence = {
  title: { bold: "Our", rest: "Presence" },
  heading: { first: "Starting at LPU.", second: "Coming to your city next." },
  text: "We pick up from your hostel, store your things safely, and drop them back when you return.",
  liveDescription: "Pick-up & drop-off across campus",
  comingSoon: "Coming soon",
  liveLegend: "Live",
  mapAlt:
    "Map of India made of small hexagons. A coral marker shows our live campus in Punjab; lavender marks show places we plan to reach.",
  notify: {
    question: "Not in your city yet? Get notified when we launch.",
    /** Plain text beside the button. There is no sign-up form yet, so it must not look like one. */
    statement: "Message us your city and we'll tell you when we launch there.",
    action: "Notify me",
    /** Accessible name of the button, by where it goes. */
    actionLabel: {
      whatsapp: "Notify me — opens WhatsApp",
      email: "Notify me — opens an email to us",
      support: "Notify me — opens our support page",
    },
  },
};

export const landingCta = {
  title: { before: "Ready to go home", highlight: "light", after: "?" },
  text: (basicPrice: string, days: number) =>
    `Book your pick-up in a few minutes. Plans from ${basicPrice} for ${days} days.`,
  action: "Book Now",
};
