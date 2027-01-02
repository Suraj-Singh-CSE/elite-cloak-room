import Image from "next/image";
import { CtaBand } from "@/components/sections/cta-band";
import { FeatureCard } from "@/components/sections/feature-card";
import { PageHero } from "@/components/sections/page-hero";
import { PageSection } from "@/components/sections/page-section";
import { StepList, type Step } from "@/components/sections/step-list";
import { Link } from "@/components/ui/link";
import {
  faqSection,
  faqTopics,
  howItWorksCta,
  howItWorksHero,
  howItWorksMetadata,
  safety,
  steps,
  timeline,
  whatWeStore,
} from "@/content/how-it-works";
import { stepIllustrations } from "@/lib/illustrations";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { FaqTopics } from "./_parts/faq-topics";
import { ItemList } from "./_parts/item-list";
import { Timeline } from "./_parts/timeline";
import { timelineDates } from "./_parts/timeline-dates";

export const metadata = pageMetadata({ ...howItWorksMetadata, path: routes.howItWorks });

/*
 * The design's illustrations, the same as on the home page (src/lib/illustrations.ts), used with
 * the owner's confirmation. As in the design, the first two are 470 × 313 pixels and the others
 * 330 × 330, on a panel of 520 × 380. Steps 1 and 3 sit on the page grey, 2 and 4 on lavender.
 */
const stepList: Step[] = steps.map(({ illustration, ...step }, index) => ({
  ...step,
  mediaBackground: index % 2 === 0 ? "page" : "lavender",
  media: (
    <Image
      {...stepIllustrations[step.id]}
      alt={illustration}
      unoptimized
      className={
        index < 2
          ? "aspect-[470/313] h-auto max-h-full w-full max-w-117.5 rounded-2xl object-contain"
          : "aspect-square h-full max-h-82.5 w-auto rounded-2xl object-contain"
      }
    />
  ),
}));

const dates = timelineDates(timeline.example);

function Title({ bold, rest }: { bold: string; rest: string }) {
  return (
    <>
      <strong>{bold}</strong>
      {rest}
    </>
  );
}

export default function HowItWorksPage() {
  return (
    <>
      <PageHero
        eyebrow={howItWorksHero.eyebrow}
        title={
          <>
            {howItWorksHero.titleStart}
            <em>{howItWorksHero.titleHighlight}</em>
            {howItWorksHero.titleEnd}
          </>
        }
        lead={howItWorksHero.lead}
      />

      <PageSection label="The four steps">
        {/* No heading in the design; this one keeps the heading levels in order. */}
        <h2 className="sr-only">The four steps</h2>
        <StepList steps={stepList} firstMedia="start" />
      </PageSection>

      <PageSection
        id="what-we-store"
        background="page"
        heading={{ title: <Title bold={whatWeStore.title} rest={whatWeStore.titleRest} /> }}
      >
        <div className="grid items-start gap-8 md:grid-cols-2">
          <ItemList kind="stored" {...whatWeStore.stored} />
          <ItemList kind="not-stored" {...whatWeStore.notStored} />
        </div>
        <p className="text-body-md">
          <Link href={whatWeStore.policyLink.href}>{whatWeStore.policyLink.label}</Link>
        </p>
      </PageSection>

      <PageSection
        id="safety"
        heading={{ title: <Title bold={safety.title} rest={safety.titleRest} /> }}
      >
        <ul className="grid items-stretch gap-6 sm:grid-cols-2 lg:grid-cols-4">
          {safety.cards.map((card) => (
            <FeatureCard key={card.title} as="li" {...card} />
          ))}
        </ul>
      </PageSection>

      <PageSection
        id="timeline"
        background="page"
        heading={{ title: <Title bold={timeline.title} rest={timeline.titleRest} /> }}
      >
        <Timeline
          stops={[
            { date: dates.bookedOn, label: timeline.labels.book },
            { date: dates.pickUp, label: timeline.labels.pickUp },
            {
              date: `${dates.pickUp} – ${dates.storedUntil}`,
              label: timeline.labels.stored,
              highlight: true,
            },
            { date: dates.storedUntil, label: timeline.labels.dropOff },
          ]}
        />
        <p className="text-label text-muted">{timeline.note}</p>
      </PageSection>

      <PageSection
        id="faq"
        heading={{ title: <Title bold={faqSection.title} rest={faqSection.titleRest} /> }}
      >
        <FaqTopics topics={faqTopics} label={faqSection.topicsLabel} />
        <p className="text-body-md">
          <Link href={faqSection.supportLink.href}>{faqSection.supportLink.label}</Link>
        </p>
      </PageSection>

      <CtaBand
        title={
          <>
            {howItWorksCta.titleStart}
            <em>{howItWorksCta.titleHighlight}</em>
            {howItWorksCta.titleEnd}
          </>
        }
        text={howItWorksCta.text}
        primaryAction={howItWorksCta.action}
      />
    </>
  );
}
