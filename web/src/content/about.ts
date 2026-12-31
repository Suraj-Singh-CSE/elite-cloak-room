import { formatRupees, settings } from "@elite-cloak-room/config";
import type { CtaBandProps } from "@/components/sections/cta-band";
import type { FeatureCardProps } from "@/components/sections/feature-card";
import type { PageHeroProps } from "@/components/sections/page-hero";
import { routes } from "@/lib/routes";

/*
 * Text of the About Us page. Import it in server components only: it reads the settings file.
 * Text in [square brackets] is a placeholder from the design, for the client to replace.
 */

export const aboutMetadata = {
  title: "About Us",
  description:
    "Elite Cloak Room was started at LPU to give students a safe place for their things during the break: pick-up from the hostel, secure storage and drop-off when they return.",
};

export const aboutHero = {
  eyebrow: "About us",
  titleStart: "Built by students,",
  titleHighlight: "for students",
  lead: "We started at LPU to solve a problem every hosteller knows: where do your things go during the break?",
} satisfies Omit<PageHeroProps, "title"> & { titleStart: string; titleHighlight: string };

export const aboutStory = {
  titleBold: "Our",
  titleRest: "story",
  paragraphs: [
    "Every summer, thousands of students pack up their hostel rooms and carry mattresses, buckets and boxes back home — or pay for expensive transport.",
    "Elite Cloak Room was started to make that simple: we pick up your things from your hostel, keep them safe in our warehouse, and bring them back when you return.",
  ],
  /** Shown in coral until the client sends the real story. */
  placeholder:
    "[Placeholder — the client's own story: who started it, when, and why. 2–3 short paragraphs.]",
  photo: { title: "Founder / team photo", note: "Client to provide" },
};

type Card = Pick<FeatureCardProps, "icon" | "title" | "description">;

export const aboutValues = {
  titleBold: "What we",
  titleRest: "stand for",
  cards: [
    {
      icon: "zap",
      title: "Our mission",
      description:
        "Make the end of every semester stress-free — no carrying, no clutter, no worry.",
    },
    {
      icon: "shield",
      title: "Our promise",
      description:
        "Your things are handled with care, tracked, and returned exactly as you left them.",
    },
    {
      icon: "map-pin",
      title: "Our vision",
      description: "Start at LPU and grow to campuses, railway stations and cities across India.",
    },
  ] satisfies Card[],
};

export const aboutSafety = {
  titleBold: "Why",
  titleRest: "students trust us",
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
  ] satisfies Card[],
};

export type TeamMember = { id: string; name: string; role: string; bio: string };

/** Placeholders from the design until the client sends names, photos and bios. */
export const aboutTeam = {
  titleBold: "Meet the",
  titleRest: "team",
  members: [
    {
      id: "founder",
      name: "[Name]",
      role: "Founder",
      bio: "Photo and short bio — client to provide",
    },
    {
      id: "operations",
      name: "[Name]",
      role: "Operations",
      bio: "Photo and short bio — client to provide",
    },
    {
      id: "support",
      name: "[Name]",
      role: "Customer support",
      bio: "Photo and short bio — client to provide",
    },
  ] satisfies TeamMember[],
};

export const aboutCta = {
  titleStart: "Ready to go home",
  titleHighlight: "light",
  titleEnd: "?",
  text: `Book your pick-up in a few minutes. Plans from ${formatRupees(settings.plans.basic.pricePaise)} for ${settings.storage.includedDays} days.`,
  primaryAction: { label: "Book Now", href: routes.book },
} satisfies Omit<CtaBandProps, "title"> &
  Record<"titleStart" | "titleHighlight" | "titleEnd", string>;
