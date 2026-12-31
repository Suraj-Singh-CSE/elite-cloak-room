import type { Settings } from "@elite-cloak-room/config";
import type { Contact } from "@/config/site";
import { emailLink, whatsappLink } from "@/lib/contact-links";
import { routes } from "@/lib/routes";

/*
 * Data of the "Our Presence" section, from packages/config. The functions take their data as an
 * argument, so the tests can try other places and contact details.
 */

export type Location = Settings["locations"][number];

/** "LPU Campus, Punjab". */
export function locationName(location: Location): string {
  return `${location.name}, ${location.state}`;
}

/** Live campuses and the places that are coming soon, each in the order of the settings file. */
export function locationsByStatus(locations: readonly Location[]) {
  return {
    live: locations.filter((location) => location.status === "live"),
    comingSoon: locations.filter((location) => location.status === "coming-soon"),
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
