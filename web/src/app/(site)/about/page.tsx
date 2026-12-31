import { settings } from "@elite-cloak-room/config";
import { CtaBand } from "@/components/sections/cta-band";
import { FeatureCard } from "@/components/sections/feature-card";
import { PageHero } from "@/components/sections/page-hero";
import { PageSection } from "@/components/sections/page-section";
import {
  aboutCta,
  aboutHero,
  aboutMetadata,
  aboutPresence,
  aboutSafety,
  aboutStory,
  aboutTeam,
  aboutValues,
} from "@/content/about";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { PresenceSection } from "./_parts/presence-section";
import { StorySection } from "./_parts/story-section";
import { TeamCard } from "./_parts/team-card";

export const metadata = pageMetadata({ ...aboutMetadata, path: routes.about });

export default function AboutPage() {
  return (
    <>
      <PageHero
        eyebrow={aboutHero.eyebrow}
        title={
          <>
            {aboutHero.titleStart} <em>{aboutHero.titleHighlight}</em>
          </>
        }
        lead={aboutHero.lead}
      />

      <StorySection story={aboutStory} />

      <PageSection
        background="page"
        heading={{
          title: (
            <>
              <strong>{aboutValues.titleBold}</strong> {aboutValues.titleRest}
            </>
          ),
        }}
      >
        <ul className="grid gap-6 md:grid-cols-3">
          {aboutValues.cards.map((card) => (
            <FeatureCard key={card.title} {...card} variant="white" as="li" />
          ))}
        </ul>
      </PageSection>

      <PageSection
        heading={{
          title: (
            <>
              <strong>{aboutSafety.titleBold}</strong> {aboutSafety.titleRest}
            </>
          ),
        }}
      >
        <ul className="grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
          {aboutSafety.cards.map((card) => (
            <FeatureCard key={card.title} {...card} as="li" />
          ))}
        </ul>
      </PageSection>

      <PresenceSection text={aboutPresence} locations={settings.locations} />

      <PageSection
        heading={{
          title: (
            <>
              <strong>{aboutTeam.titleBold}</strong> {aboutTeam.titleRest}
            </>
          ),
        }}
      >
        <ul className="grid gap-6 md:grid-cols-3">
          {aboutTeam.members.map((member) => (
            <TeamCard key={member.id} member={member} />
          ))}
        </ul>
      </PageSection>

      <CtaBand
        title={
          <>
            {aboutCta.titleStart} <em>{aboutCta.titleHighlight}</em>
            {aboutCta.titleEnd}
          </>
        }
        text={aboutCta.text}
        primaryAction={aboutCta.primaryAction}
      />
    </>
  );
}
