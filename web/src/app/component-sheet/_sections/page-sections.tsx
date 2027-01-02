import Image from "next/image";
import { formatRupees, settings } from "@elite-cloak-room/config";
import { Container } from "@/components/layout/container";
import { CampusCard } from "@/components/sections/campus-card";
import { CheckList } from "@/components/sections/check-list";
import { CtaBand } from "@/components/sections/cta-band";
import { FaqAccordion, type FaqItem } from "@/components/sections/faq-accordion";
import { FeatureCard, type FeatureCardProps } from "@/components/sections/feature-card";
import { PageSection } from "@/components/sections/page-section";
import { PlanCard } from "@/components/sections/plan-card";
import { PresenceSection } from "@/components/sections/presence-section";
import { StepList, type Step } from "@/components/sections/step-list";
import { stepIllustrations } from "@/lib/illustrations";
import { routes } from "@/lib/routes";
import { Example, GroupTitle } from "./parts";

const { basic, group } = settings.plans;
const days = settings.storage.includedDays;
const freeDays = settings.visits.freeFromDaysAhead;

function itemName(id: string) {
  return settings.items.find((item) => item.id === id)?.name.toLowerCase() ?? id;
}

const groupSaving = Math.floor((1 - group.pricePerPersonPaise / basic.pricePaise) * 100);

const faqItems: FaqItem[] = [
  {
    id: "included",
    question: `What's included in the ${days} days?`,
    answer: `Storage of your items in our secure warehouse for ${days} days, plus free pick-up from your hostel and drop-off when you book ${freeDays}+ days ahead.`,
  },
  {
    id: "longer",
    question: "What if I need storage for longer?",
    answer: `You can extend week by week, for ${formatRupees(settings.storage.extraWeekPaise)} a week.`,
  },
  {
    id: "pay",
    question: "When do I pay?",
    answer: "When you book. The final price is shown at checkout.",
  },
];

/* The design's illustrations of the first two steps, as on "How it works". */
function StepPicture({ id, alt }: { id: "book" | "pick-up"; alt: string }) {
  return (
    <Image
      {...stepIllustrations[id]}
      alt={alt}
      unoptimized
      className="aspect-[470/313] h-auto max-h-full w-full max-w-117.5 rounded-2xl object-contain"
    />
  );
}

const steps: Step[] = [
  {
    id: "book",
    title: "Book online",
    description: "Choose a plan, add your items and pick a pick-up date and time slot.",
    points: ["Choose Basic, Group or Custom", "Pick a date and a time slot", "Pay securely online"],
    media: <StepPicture id="book" alt="Student booking on a phone" />,
  },
  {
    id: "pick-up",
    title: "We pick up",
    description: "Our team comes to your hostel in your chosen slot and collects everything.",
    points: ["We check your items against your list", "Every item is photographed and QR-tagged"],
    media: <StepPicture id="pick-up" alt="Luggage loaded onto a pick-up truck" />,
  },
];

const safetyCards: Omit<FeatureCardProps, "as">[] = [
  { icon: "camera", title: "Photos at pick-up", description: "Every item is photographed." },
  { icon: "qr", title: "QR tag on every item", description: "Nothing gets mixed up." },
  { icon: "shield", title: "Secure warehouse", description: "Locked, monitored storage." },
  { icon: "receipt", title: "Damage cover", description: "If something is damaged, we fix it." },
];

const gridClasses = "grid gap-6 sm:grid-cols-2";

export function PageSectionExample() {
  return (
    <>
      <GroupTitle>
        {'PageSection: heading, background="page" (default: white), spacing="md"'}
      </GroupTitle>
      <div className="overflow-hidden rounded-2xl border border-line">
        <PageSection
          background="page"
          heading={{
            title: (
              <>
                <strong>Ways</strong> to save
              </>
            ),
            subtitle: "Any section of a public page: its background, width, heading and content.",
          }}
        >
          <p className="text-body text-muted">The content of the section goes here.</p>
        </PageSection>
      </div>
    </>
  );
}

export function CtaBandExample() {
  return (
    <>
      <Container>
        <GroupTitle>title, text, primaryAction</GroupTitle>
      </Container>
      <CtaBand
        title={
          <>
            Ready to go home <em>light</em>?
          </>
        }
        text={`Book your pick-up in a few minutes. Plans from ${formatRupees(basic.pricePaise)} for ${days} days.`}
        primaryAction={{ label: "Book Now", href: routes.book }}
      />
      <Container>
        <GroupTitle>With secondaryAction</GroupTitle>
      </Container>
      <CtaBand
        title={
          <>
            Still <em>deciding</em>?
          </>
        }
        primaryAction={{ label: "Book Now", href: routes.book }}
        secondaryAction={{ label: "See pricing", href: routes.pricing }}
      />
    </>
  );
}

export function FaqExample() {
  return (
    <div className="grid gap-8 lg:grid-cols-2">
      <Example caption={'defaultOpen={["included"]} (default: background="white")'}>
        <div className="rounded-2xl bg-white p-4 sm:p-6">
          <FaqAccordion items={faqItems} defaultOpen={["included"]} />
        </div>
      </Example>
      <Example caption={'background="page" allowMultiple'}>
        <div className="rounded-2xl bg-page p-4 sm:p-6">
          <FaqAccordion items={faqItems} background="page" allowMultiple />
        </div>
      </Example>
    </div>
  );
}

export function PlanCards() {
  return (
    <div className="mt-6 grid items-start gap-6 rounded-2xl bg-page p-4 sm:p-8 lg:grid-cols-3">
      <Example caption="featured badge, prices from the settings file">
        <PlanCard
          featured
          name={`${basic.name} Plan`}
          tagline="Everything a hostel room needs"
          badge="Most popular"
          pricePaise={basic.pricePaise}
          priceUnit={`/ ${days} days`}
          features={[
            ...basic.includes.map(
              ({ item, quantity }) => `${quantity} ${itemName(item)}${quantity > 1 ? "s" : ""}`,
            ),
            `Free pick-up & drop-off (${freeDays}+ days ahead)`,
          ]}
          action={{ label: `Choose ${basic.name}`, href: routes.book }}
        />
      </Example>
      <Example caption={'badge (default: actionVariant="primary")'}>
        <PlanCard
          name={`${group.name} Plan`}
          tagline={`${basic.name} for ${group.minPeople}–${group.maxPeople} roommates, same room`}
          badge={`Save ${groupSaving}%`}
          pricePaise={group.pricePerPersonPaise}
          priceUnit="/ person"
          features={["Full Basic bundle each", "One pick-up for the room"]}
          action={{ label: "Book with roommates", href: routes.book }}
        />
      </Example>
      <Example caption={'pricePrefix="From" actionVariant="outline"'}>
        <PlanCard
          name={`${settings.plans.custom.name} Plan`}
          tagline="Pick exactly what you store"
          badge="Flexible"
          pricePaise={settings.itemPrices.standardPaise}
          pricePrefix="From"
          priceUnit="/ item"
          features={["Choose item by item", "Live total as you add"]}
          action={{ label: "Build my plan", href: routes.book }}
          actionVariant="outline"
        />
      </Example>
      <Example caption="action without href: a plan that cannot be booked yet">
        <PlanCard
          name={`${group.name} Plan`}
          badge="Coming soon"
          pricePaise={group.pricePerPersonPaise}
          priceUnit="/ person"
          features={["Full Basic bundle each"]}
          action={{ label: "Coming soon" }}
        />
      </Example>
    </div>
  );
}

export function Steps() {
  return (
    <>
      <GroupTitle>{'StepList firstMedia="start", first mediaBackground="page"'}</GroupTitle>
      <StepList
        steps={steps.map((step, index) =>
          index === 0 ? { ...step, mediaBackground: "page" as const } : step,
        )}
        firstMedia="start"
      />
      <GroupTitle>{'StepList variant="plain", as on the home page'}</GroupTitle>
      <StepList variant="plain" steps={steps.map((step) => ({ ...step, points: undefined }))} />
    </>
  );
}

export function FeatureCards() {
  return (
    <>
      <GroupTitle>{'variant="lavender" (default) as="li"'}</GroupTitle>
      <ul className="grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
        {safetyCards.map((card) => (
          <FeatureCard key={card.title} as="li" {...card} />
        ))}
      </ul>
      <GroupTitle>{'layout="inline", as the offers on Pricing'}</GroupTitle>
      <ul className="grid gap-6 lg:grid-cols-3">
        <FeatureCard
          as="li"
          layout="inline"
          icon="gift"
          title="Refer a friend"
          description="Share your referral code. When a friend books, you both get a discount."
        />
      </ul>
      <GroupTitle>{'variant="white", on the page background'}</GroupTitle>
      <ul className="grid gap-6 rounded-2xl bg-page p-4 sm:p-8 lg:grid-cols-3">
        <FeatureCard
          as="li"
          variant="white"
          icon="zap"
          title="Our mission"
          description="Make the end of every semester stress-free."
        />
        <FeatureCard
          as="li"
          variant="white"
          icon="map-pin"
          title="Our vision"
          description="Start at LPU and grow to campuses across India."
        />
      </ul>
    </>
  );
}

export function CampusAndChecks() {
  const [location] = settings.locations;

  return (
    <>
      <GroupTitle>CampusCard, from the settings file</GroupTitle>
      <div className={`${gridClasses} rounded-2xl bg-lavender-soft p-4 sm:p-8`}>
        {location && (
          <Example caption={`status="${location.status}"`}>
            <CampusCard
              name={`${location.name}, ${location.state}`}
              description="Pick-up & drop-off across campus"
              status={location.status}
            />
          </Example>
        )}
        <Example caption={'status="coming-soon"'}>
          <CampusCard name="New campus" description="Opening soon" status="coming-soon" />
        </Example>
      </div>

      <GroupTitle>CheckList</GroupTitle>
      <div className="grid gap-8 sm:grid-cols-3">
        <Example caption={'(default: size="sm" tone="success")'}>
          <CheckList items={["One pick-up for the room", "Separate drop-off dates"]} />
        </Example>
        <Example
          caption={'tone="coral", on navy'}
          onNavy
          className="rounded-xl bg-navy p-5 text-white"
        >
          <CheckList tone="coral" items={["1 mattress", "1 bucket"]} />
        </Example>
        <Example caption={'size="md"'}>
          <CheckList size="md" items={["Pick a date and a time slot", "Pay securely online"]} />
        </Example>
      </div>
    </>
  );
}

/** The real section, with the campuses from the settings file and "Notify me" going to Support. */
export function PresenceExample() {
  return (
    <PresenceSection
      locations={settings.locations}
      notify={{ href: routes.support, destination: "support" }}
    />
  );
}
