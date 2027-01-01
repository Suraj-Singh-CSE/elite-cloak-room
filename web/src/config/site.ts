import { isConfirmed, settings } from "@elite-cloak-room/config";
import { toContactDetail, type ContactDetail } from "@/lib/contact-links";
import { parseSiteUrl } from "@/lib/site-url";

/*
 * Contact details from packages/config/settings.json, in the form the navbar and footer need.
 * Import this only in server components: a client component would send all settings to the browser.
 */

export type Contact = Record<"phone" | "whatsapp" | "email", ContactDetail>;

/** Full profile addresses. A null address shows the icon without a link. */
export type SocialProfiles = typeof settings.contact.socialProfiles;

export const businessName = settings.business.name;

/**
 * The website's public address, for canonical links and link previews. It differs between your
 * computer, a test deployment and the live site, so it is an environment variable and not a business
 * setting. Without SITE_URL it is http://localhost:3000. It is read when the site is built.
 */
export const siteUrl: URL = parseSiteUrl(process.env.SITE_URL);

export const contact: Contact = {
  phone: toContactDetail(settings.contact.phone, isConfirmed("contact.phone")),
  whatsapp: toContactDetail(settings.contact.whatsapp, isConfirmed("contact.whatsapp")),
  email: toContactDetail(settings.contact.email, isConfirmed("contact.email")),
};

export const socialProfiles: SocialProfiles = settings.contact.socialProfiles;
