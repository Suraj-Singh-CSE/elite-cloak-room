import { formatRupees, type Settings } from "@elite-cloak-room/config";
import type { PlanCardProps } from "@/components/sections/plan-card";
import { emailLink, whatsappLink } from "@/lib/contact-links";
import type { Contact } from "@/config/site";
import { routes } from "@/lib/routes";
import { landingPricing } from "@/content/landing";

/*
 * Everything on the home page that comes from packages/config. The functions take the settings as
 * an argument, so the tests can try other values and switches.
 */

type Location = Settings["locations"][number];

/** "1 mattress", or "Up to 2 pillows" when the plan allows more than one. */
export function includedItemLabel(settings: Settings, itemId: string, quantity: number): string {
  const name = settings.items.find((item) => item.id === itemId)?.name.toLowerCase() ?? itemId;
  return quantity === 1 ? `1 ${name}` : `Up to ${quantity} ${name}s`;
}

/** The Group plan's saving per person against Basic, rounded down: 10 for ₹499 against ₹559. */
export function groupSavingPercent(settings: Settings): number {
  const { basic, group } = settings.plans;
  return Math.floor((1 - group.pricePerPersonPaise / basic.pricePaise) * 100);
}

export type LandingPlan = PlanCardProps & { id: "basic" | "group" | "custom" };

/**
 * The three plan cards. A plan whose switch is off (features.groupBooking, features.customPlan) is
 * still shown, as in the design, but with a "Coming soon" tag and a link to the Pricing page instead
 * of booking.
 */
export function landingPlans(settings: Settings): LandingPlan[] {
  const { plans, storage, visits, features, items, itemPrices } = settings;
  const text = landingPricing.plans;

  const unavailable = {
    badge: landingPricing.comingSoonBadge,
    action: { label: landingPricing.comingSoonAction, href: routes.pricing },
    actionVariant: "outline" as const,
  };

  const bulkyNames = items
    .filter((item) => item.size === "bulky")
    .map((item) => item.name.toLowerCase())
    .join(", ");

  const basic: LandingPlan = {
    id: "basic",
    name: `${plans.basic.name} Plan`,
    tagline: text.basic.tagline,
    badge: text.basic.badge,
    pricePaise: plans.basic.pricePaise,
    priceUnit: text.basic.priceUnit(storage.includedDays),
    features: [
      ...plans.basic.includes.map(({ item, quantity }) =>
        includedItemLabel(settings, item, quantity),
      ),
      text.basic.freeVisitsFeature(visits.freeFromDaysAhead),
    ],
    action: { label: text.basic.action, href: routes.book },
    featured: true,
  };

  const group: LandingPlan = {
    id: "group",
    name: `${plans.group.name} Plan`,
    tagline: text.group.tagline(plans.group.minPeople, plans.group.maxPeople),
    badge: text.group.badge(groupSavingPercent(settings)),
    pricePaise: plans.group.pricePerPersonPaise,
    priceUnit: text.group.priceUnit,
    features: text.group.features,
    action: { label: text.group.action, href: routes.book },
    ...(features.groupBooking ? {} : unavailable),
  };

  const custom: LandingPlan = {
    id: "custom",
    name: `${plans.custom.name} Plan`,
    tagline: text.custom.tagline,
    badge: text.custom.badge,
    pricePaise: itemPrices.standardPaise,
    pricePrefix: text.custom.pricePrefix,
    priceUnit: text.custom.priceUnit,
    features: [
      text.custom.features[0],
      ...(bulkyNames ? [text.custom.bulkyFeature(bulkyNames)] : []),
      ...text.custom.features.slice(1),
      ...(features.packing ? [text.custom.packingFeature] : []),
    ],
    action: { label: text.custom.action, href: routes.book },
    actionVariant: "outline",
    ...(features.customPlan ? {} : unavailable),
  };

  return [basic, group, custom];
}

/** "extra box/bag ₹149 · cooler ₹299 · extend ₹149/week", with packing and same day when on. */
export function addOnsLine(settings: Settings): string {
  const text = landingPricing.addOns;
  const { itemPrices, packing, visits, storage, features } = settings;
  const parts = [
    `${text.extraItem} ${formatRupees(itemPrices.standardPaise)}`,
    `${text.bulkyItem} ${formatRupees(itemPrices.bulkyPaise)}`,
    features.packing && `${text.packing} ${formatRupees(packing.pricePaise)}`,
    features.sameDay &&
      visits.sameDayPaise !== null &&
      `${text.sameDay} ${formatRupees(visits.sameDayPaise)}`,
    `${text.extraWeek} ${formatRupees(storage.extraWeekPaise)}${text.perWeek}`,
  ];
  return `${text.label}: ${parts.filter(Boolean).join(" · ")}`;
}

/** The early-bird banner, or null while features.earlyBird is off. */
export function earlyBirdText(settings: Settings): string | null {
  if (!settings.features.earlyBird) return null;
  const { fromDaysAhead, percent } = settings.discounts.earlyBird;
  return landingPricing.earlyBird(fromDaysAhead, percent);
}

/** "LPU Campus, Punjab". */
export function locationName(location: Location): string {
  return `${location.name}, ${location.state}`;
}

export function locationsByStatus(settings: Settings) {
  return {
    live: settings.locations.filter((location) => location.status === "live"),
    comingSoon: settings.locations.filter((location) => location.status === "coming-soon"),
  };
}

export type NotifyTarget = { href: string; destination: "whatsapp" | "email" | "support" };

/**
 * Where "Notify me" goes. There is no sign-up form or API for it yet, so it opens WhatsApp, or an
 * email, once that contact detail is confirmed in the settings; until then, the Support page.
 */
export function notifyTarget(contact: Contact): NotifyTarget {
  const whatsapp = whatsappLink(contact.whatsapp);
  if (whatsapp) return { href: whatsapp, destination: "whatsapp" };
  const email = emailLink(contact.email);
  if (email) return { href: email, destination: "email" };
  return { href: routes.support, destination: "support" };
}
