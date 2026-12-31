import { formatRupees, settings } from "@elite-cloak-room/config";
import { CtaBand } from "@/components/sections/cta-band";
import { contact } from "@/config/site";
import { landingCta, landingMetadata, landingPricing } from "@/content/landing";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { LandingHero } from "./_landing/hero";
import {
  addOnsLine,
  earlyBirdText,
  landingPlans,
  locationsByStatus,
  notifyTarget,
} from "./_landing/landing-data";
import { LandingOperation } from "./_landing/operation";
import { LandingPresence } from "./_landing/presence";
import { LandingPricing } from "./_landing/pricing";
import { LandingServices } from "./_landing/services";

export const metadata = pageMetadata({
  description: landingMetadata.description,
  path: routes.home,
});

/** The home page: "Landing — final (v2)" in Figma (frame 2081:1428). */
export default function HomePage() {
  const { live, comingSoon } = locationsByStatus(settings);
  const { title } = landingCta;

  return (
    <>
      <LandingHero />
      <LandingServices packingAvailable={settings.features.packing} />
      <LandingOperation />
      <LandingPricing
        subtitle={landingPricing.subtitle(
          settings.storage.includedDays,
          settings.visits.freeFromDaysAhead,
        )}
        plans={landingPlans(settings)}
        earlyBird={earlyBirdText(settings)}
        addOns={addOnsLine(settings)}
      />
      <LandingPresence live={live} comingSoon={comingSoon} notify={notifyTarget(contact)} />
      <CtaBand
        title={
          <>
            {title.before} <em>{title.highlight}</em>
            {title.after}
          </>
        }
        text={landingCta.text(
          formatRupees(settings.plans.basic.pricePaise),
          settings.storage.includedDays,
        )}
        primaryAction={{ label: landingCta.action, href: routes.book }}
      />
    </>
  );
}
