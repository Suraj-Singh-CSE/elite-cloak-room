import type { ReactNode } from "react";
import { PageSection } from "@/components/sections/page-section";
import { SectionHeading } from "@/components/sections/section-heading";
import { Badge } from "@/components/ui/badge";
import { ButtonLink } from "@/components/ui/button";
import { landingServices, type ServiceText } from "@/content/landing";
import { routes } from "@/lib/routes";
import { IconBubble } from "./icon-bubble";
import { BagIcon, TruckBadge, TruckFastIcon, WarehouseIcon } from "./landing-images";

const icons: Record<ServiceText["id"], ReactNode> = {
  "cloak-room": <WarehouseIcon />,
  // Figma has a raster truck here (node 2081:1509); the vector truck from the hero is the same icon.
  "pick-up": <TruckFastIcon />,
  packaging: <BagIcon />,
};

export type LandingServicesProps = {
  /** features.packing from the settings. While it is off, packaging is marked "Coming soon". */
  packingAvailable: boolean;
};

/** Figma: "Services We Offer", frame 2081:1485. */
export function LandingServices({ packingAvailable }: LandingServicesProps) {
  const { title } = landingServices;

  return (
    <PageSection background="page" spacing="lg" label={`${title.bold} ${title.rest}`}>
      <div className="flex flex-col items-center gap-12 md:gap-25">
        <div className="flex w-full items-center justify-between gap-8">
          <SectionHeading
            title={
              <>
                <strong>{title.bold}</strong> {title.rest}
              </>
            }
          />
          <span className="max-md:hidden">
            <TruckBadge />
          </span>
        </div>

        <ul className="grid w-full gap-10 md:grid-cols-3 md:gap-18.75">
          {landingServices.items.map((service) => {
            const comingSoon = service.id === "packaging" && !packingAvailable;
            return (
              <li key={service.id} className="flex flex-col gap-5">
                <div className="flex flex-col items-start gap-3.75">
                  <IconBubble>{icons[service.id]}</IconBubble>
                  <h3 className="flex flex-wrap items-center gap-x-2.5 gap-y-1 text-title-lg leading-tight font-semibold text-navy">
                    {service.title}
                    {comingSoon && <Badge tone="lavender">{landingServices.comingSoonBadge}</Badge>}
                  </h3>
                </div>
                <p className="text-body-sm leading-normal text-ink-light">
                  {comingSoon ? landingServices.packagingComingSoon : service.description}
                </p>
              </li>
            );
          })}
        </ul>

        <ButtonLink href={routes.pricing} size="xl" className="min-w-62.5">
          {landingServices.action}
        </ButtonLink>
      </div>
    </PageSection>
  );
}
