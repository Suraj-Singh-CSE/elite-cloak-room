import { settings } from "@elite-cloak-room/config";
import { FaqAccordion, type FaqItem } from "@/components/sections/faq-accordion";
import { FeatureCard } from "@/components/sections/feature-card";
import { PageHero } from "@/components/sections/page-hero";
import { PageSection } from "@/components/sections/page-section";
import { PlanCard } from "@/components/sections/plan-card";
import { Badge } from "@/components/ui/badge";
import { Link } from "@/components/ui/link";
import {
  addOns,
  addOnsSection,
  calculatorItems,
  calculatorSection,
  calculatorText,
  compareTable,
  comingSoon,
  earlyBirdBanner,
  faqSection,
  offers,
  offersSection,
  plans,
  pricingFaq,
  pricingHero,
  pricingMetadata,
  refundPolicyLink,
} from "@/content/pricing";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { AddOnCard } from "./_parts/add-on-card";
import { calculatorRules } from "./_parts/calculator-rules";
import { CompareTable } from "./_parts/compare-table";
import { EarlyBirdBanner } from "./_parts/early-bird-banner";
import { PriceCalculator } from "./_parts/price-calculator";

export const metadata = pageMetadata({ ...pricingMetadata, path: routes.pricing });

/** The refund answer also links to the policy. */
const faqItems: FaqItem[] = pricingFaq.map((item) =>
  item.id === "refund"
    ? {
        ...item,
        answer: (
          <>
            <p>{item.answer}</p>
            <p>
              <Link href={refundPolicyLink.href}>{refundPolicyLink.label}</Link>
            </p>
          </>
        ),
      }
    : item,
);

function Title({ bold, rest }: { bold: string; rest: string }) {
  return (
    <>
      <strong>{bold}</strong>
      {rest}
    </>
  );
}

export default function PricingPage() {
  return (
    <>
      <PageHero
        eyebrow={pricingHero.eyebrow}
        title={
          <>
            {pricingHero.title}
            <em>{pricingHero.titleHighlight}</em>
          </>
        }
        lead={pricingHero.lead}
      />

      <PageSection label="Plans" className="md:pt-14">
        {/* No heading in the design; this one keeps the heading levels in order. */}
        <h2 className="sr-only">Plans</h2>
        <EarlyBirdBanner {...earlyBirdBanner} comingSoonLabel={comingSoon} />
        <ul className="grid items-start gap-6 lg:grid-cols-3">
          {plans.map((plan) => (
            <li key={plan.name} className="flex">
              <PlanCard {...plan} className="w-full" />
            </li>
          ))}
        </ul>
      </PageSection>

      <PageSection
        id="compare"
        background="page"
        heading={{ title: <Title bold={compareTable.title} rest={compareTable.titleRest} /> }}
      >
        <CompareTable
          caption={compareTable.caption}
          columns={compareTable.columns}
          rows={compareTable.rows}
          comingSoonLabel={comingSoon}
        />
      </PageSection>

      <PageSection
        id="add-ons"
        heading={{
          title: <Title bold={addOnsSection.title} rest={addOnsSection.titleRest} />,
          subtitle: addOnsSection.subtitle,
        }}
      >
        <ul className="grid items-start gap-5 sm:grid-cols-2 lg:grid-cols-5">
          {addOns.map((addOn) => (
            <AddOnCard key={addOn.id} addOn={addOn} comingSoonLabel={comingSoon} />
          ))}
        </ul>
      </PageSection>

      <PageSection
        id="calculator"
        background="page"
        heading={{
          title: <Title bold={calculatorSection.title} rest={calculatorSection.titleRest} />,
          subtitle: calculatorSection.subtitle,
        }}
      >
        <PriceCalculator
          rules={calculatorRules(settings)}
          text={calculatorText}
          items={calculatorItems}
          bookHref={routes.book}
        />
      </PageSection>

      <PageSection
        id="offers"
        heading={{ title: <Title bold={offersSection.title} rest={offersSection.titleRest} /> }}
      >
        <ul className="grid items-start gap-6 lg:grid-cols-3">
          {offers.map(({ available, description, ...offer }) => (
            <FeatureCard
              key={offer.title}
              as="li"
              layout="inline"
              {...offer}
              description={
                <>
                  <p>{description}</p>
                  {!available && (
                    <Badge tone="coral" size="sm" className="mt-2">
                      {comingSoon}
                    </Badge>
                  )}
                </>
              }
            />
          ))}
        </ul>
      </PageSection>

      <PageSection
        id="faq"
        background="page"
        heading={{ title: <Title bold={faqSection.title} rest={faqSection.titleRest} /> }}
      >
        <FaqAccordion items={faqItems} background="page" defaultOpen={[pricingFaq[0]!.id]} />
      </PageSection>
    </>
  );
}
