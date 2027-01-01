import type { ReactNode } from "react";
import { AccountParts } from "./account-parts";
import { BadgesAndPills } from "./badges-and-pills";
import { Buttons } from "./buttons";
import { Cards } from "./cards";
import { Checkboxes, Inputs } from "./forms";
import { Icons } from "./icons";
import { Links } from "./links";
import { FooterExample, Navbars } from "./navbar-and-footer";
import {
  CampusAndChecks,
  CtaBandExample,
  FaqExample,
  FeatureCards,
  PageSectionExample,
  PlanCards,
  PresenceExample,
  Steps,
} from "./page-sections";
import { Titles } from "./titles";
import { Colours, SpacingRadiusShadows, Typography } from "./tokens";

type SheetSection = {
  id: string;
  title: string;
  note: string;
  content: ReactNode;
  /** For parts that reach both edges of the screen. They add their own side spacing. */
  fullWidth?: boolean;
};

/** The sheet, in order. The contents list and the numbers follow from this list. */
export const sections: SheetSection[] = [
  {
    id: "colours",
    title: "Colours",
    note: "The only colours the site may use. The value is the one the browser shows.",
    content: <Colours />,
  },
  {
    id: "typography",
    title: "Typography",
    note: "All text is Lato. Each size brings its own line height.",
    content: <Typography />,
  },
  {
    id: "spacing",
    title: "Spacing, radius and shadows",
    note: "Spacing goes in steps of 4px. Radius and shadow depend on the kind of element.",
    content: <SpacingRadiusShadows />,
  },
  {
    id: "buttons",
    title: "Buttons",
    note: "For actions. Use ButtonLink, which looks the same, to go to another page.",
    content: <Buttons />,
  },
  {
    id: "links",
    title: "Links",
    note: "For links inside or beside text. They take the size of the text around them.",
    content: <Links />,
  },
  {
    id: "inputs",
    title: "Inputs",
    note: "Every field has a label. An error or success message takes the place of the hint.",
    content: <Inputs />,
  },
  {
    id: "checkboxes",
    title: "Checkboxes",
    note: "Small ones for account forms, medium ones for the booking flow.",
    content: <Checkboxes />,
  },
  {
    id: "account-parts",
    title: "Sign-up and login parts",
    note: "The code boxes, banners, password checklist and step progress of the account screens.",
    content: <AccountParts />,
  },
  {
    id: "badges",
    title: "Badges and pills",
    note: "Badges show a status. Pills are plain labels for lists. Neither can be clicked.",
    content: <BadgesAndPills />,
  },
  {
    id: "cards",
    title: "Cards",
    note: "Boxes that group content. Shown on the page background, where shadows are visible.",
    content: <Cards />,
  },
  {
    id: "titles",
    title: "Page hero and section headings",
    note: "PageHero opens an inner public page. SectionHeading, or SectionTitle alone, starts each section below it.",
    content: <Titles />,
    fullWidth: true,
  },
  {
    id: "page-section",
    title: "Page section",
    note: "The band that holds each part of a public page. Use it with the blocks below, so every page has the same widths and spacing.",
    content: <PageSectionExample />,
  },
  {
    id: "plan-cards",
    title: "Plan cards",
    note: "Prices are given in paise from the settings file; the card formats them.",
    content: <PlanCards />,
  },
  {
    id: "steps",
    title: "Steps",
    note: "The steps of the service. The dashed boxes stand in for the illustrations, which come with the pages.",
    content: <Steps />,
  },
  {
    id: "feature-cards",
    title: "Feature cards",
    note: "Benefits and values, in rows of three or four.",
    content: <FeatureCards />,
  },
  {
    id: "faq",
    title: "FAQ",
    note: "Click a question, or use Tab, Enter, Space and the arrow keys. One answer is open at a time unless allowMultiple is set.",
    content: <FaqExample />,
  },
  {
    id: "campus-and-checks",
    title: "Campus card and tick list",
    note: "Smaller parts of the sections above, also for use on their own.",
    content: <CampusAndChecks />,
  },
  {
    id: "presence",
    title: "Our Presence",
    note: "The map and campuses of the home page and About Us. background: lavender (default), page-lavender. Notify me goes where notifyTarget says.",
    content: <PresenceExample />,
    fullWidth: true,
  },
  {
    id: "cta-band",
    title: "Call to action",
    note: "The navy band near the end of the public pages.",
    content: <CtaBandExample />,
    fullWidth: true,
  },
  {
    id: "icons",
    title: "Icons",
    note: "The name under each icon is the one to pass as name, and the one used in Figma.",
    content: <Icons />,
  },
  {
    id: "navbar",
    title: "Navbar",
    note: "Below 1024px the links move into the menu button. Links lead to pages that may not exist yet. The current page’s link is coral; no link matches this page, so see the home page for that.",
    content: <Navbars />,
    fullWidth: true,
  },
  {
    id: "footer",
    title: "Footer",
    note: "Ends every public page. Contact details are placeholders until the settings file is ready.",
    content: <FooterExample />,
    fullWidth: true,
  },
];
