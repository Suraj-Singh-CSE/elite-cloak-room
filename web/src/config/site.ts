import type { ContactDetail } from "@/lib/contact-links";

/*
 * PLACEHOLDERS. The texts are the sample values from the design, not real contact details.
 * Part 0.7 replaces this file with the shared settings in packages/config.
 */

export type Contact = Record<"phone" | "whatsapp" | "email", ContactDetail>;

/** Full profile addresses. A null address shows the icon without a link. */
export type SocialProfiles = Record<"facebook" | "x" | "instagram", string | null>;

export const contact: Contact = {
  phone: { text: "+91 XXXXX XXXXX", isPlaceholder: true },
  whatsapp: { text: "+91 XXXXX XXXXX", isPlaceholder: true },
  email: { text: "hello@elitecloakroom.com", isPlaceholder: true },
};

export const socialProfiles: SocialProfiles = {
  facebook: null,
  x: null,
  instagram: null,
};
