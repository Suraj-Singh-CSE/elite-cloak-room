import { formatRupees, settings } from "@elite-cloak-room/config";
import { CtaBand } from "@/components/sections/cta-band";
import { PresenceSection } from "@/components/sections/presence-section";
import { contact } from "@/config/site";
import { landingCta, landingPricing } from "@/content/landing";
import { routes } from "@/lib/routes";
import { notifyTarget } from "@/lib/presence";
import { LandingHero } from "./hero";
import { addOnsLine, earlyBirdText, landingPlans } from "./landing-data";
import { LandingOperation } from "./operation";
import { LandingPricing } from "./pricing";
import { LandingServices } from "./services";

/**
 * The sections of the home page, "Landing — final (v2)" in Figma (frame 2081:1428). "Welcome" after
 * sign-up (D-B7) shows its pop-up over them too.
 */
export function LandingContent() {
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
      <PresenceSection locations={settings.locations} notify={notifyTarget(contact)} />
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
