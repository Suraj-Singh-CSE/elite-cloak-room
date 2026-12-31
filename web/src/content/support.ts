import { routes } from "@/lib/routes";

/*
 * Text of the Contact & Support page. Phone numbers, the email address, the address, the support
 * hours and the campuses come from packages/config; the page adds them.
 * Text in [square brackets] is a placeholder from the design, for the client to replace.
 */

export const supportMetadata = {
  title: "Contact & Support",
  description:
    "Questions about a booking, pick-up or drop-off? Call, message us on WhatsApp or email the Elite Cloak Room team.",
};

export const supportHero = {
  eyebrow: "Contact & support",
  titleStart: "We're here to",
  titleHighlight: "help",
  lead: "Questions about a booking, pick-up or drop-off? Reach us the way you like.",
};

export const supportContactCards = {
  call: { title: "Call us", action: "Call now" },
  whatsapp: {
    title: "WhatsApp",
    note: "Fastest replies · usually within 15 min",
    action: "Chat on WhatsApp",
  },
  email: {
    title: "Email",
    /** The number of hours comes from the settings. */
    note: (hours: number) => `We reply within ${hours} hours`,
    action: "Send email",
  },
  /** For screen readers, on a button that cannot be used until the detail is confirmed. */
  notReady: "not available yet",
};

export type ContactTopic = { id: string; label: string };

export const contactForm = {
  title: "Send us a message",
  subtitle: "Fill in the form and we'll get back to you.",
  fields: {
    name: { label: "Full name", placeholder: "Rahul Sharma" },
    phone: { label: "Mobile number", placeholder: "98765 43210" },
    email: { label: "Email", placeholder: "rahul@example.com" },
    topic: { label: "Topic", placeholder: "Choose a topic" },
    bookingId: { label: "Booking ID", placeholder: "e.g. ECR-10245" },
    message: { label: "Message", placeholder: "Tell us how we can help…" },
  },
  topics: [
    { id: "pick-up", label: "Pick-up" },
    { id: "drop-off", label: "Drop-off" },
    { id: "booking", label: "Booking or payment" },
    { id: "storage", label: "Items in storage" },
    { id: "other", label: "Something else" },
  ] satisfies ContactTopic[],
  submit: "Send message",
  sending: "Sending…",
  errorSummary: "Please check the fields marked in red.",
  /** Shown instead of a confirmation until online sending arrives. Nothing is sent. */
  unavailable: {
    title: "Online sending is coming soon",
    text: "Your message has not been sent. For now, please reach us another way:",
  },
  sent: {
    title: "Message sent",
    text: "Thank you. We'll get back to you soon.",
  },
  failed: {
    title: "Your message could not be sent",
    text: "Please try again, or reach us another way:",
  },
};

export const supportInfo = {
  hours: {
    title: "Support hours",
    /** Extra row from the design. The client has not said what the extended hours are. */
    extra: { label: "Pick-up & drop-off days", value: "Extended hours" },
  },
  visit: {
    title: "Visit us",
    /** Shown while settings.contact.address is null. */
    addressPlaceholder: "[Warehouse / office address — client to provide]",
    /** The campus name, city and state come from settings.locations. */
    near: (place: string) => `Near ${place}`,
    mapPlaceholder: "Google Map embed",
  },
  quickHelp: {
    title: "Quick help",
    links: [
      { label: "FAQs", href: `${routes.pricing}#faq` },
      { label: "How it works", href: routes.howItWorks },
      { label: "Refund & Cancellation", href: routes.refundPolicy },
      // The policy pages are built in part 1.7; this link moves there once that page exists.
      { label: "Items we can't store", href: routes.terms },
    ],
  },
};
