import { useId } from "react";
import Image from "next/image";
import { Container } from "@/components/layout/container";
import { CampusCard } from "@/components/sections/campus-card";
import { SectionHeading } from "@/components/sections/section-heading";
import { ButtonLink } from "@/components/ui/button";
import type { aboutPresence } from "@/content/about";
import { IndiaMap } from "./india-map";
import { campusName, mapMarkers, splitLocations, type Location } from "./presence";

type PresenceSectionProps = {
  text: typeof aboutPresence;
  /** From settings.locations. */
  locations: readonly Location[];
};

function LegendItem({ hex, children }: { hex: "live" | "soon"; children: string }) {
  return (
    <li className="flex items-center gap-2.5 rounded-full bg-white py-3 pr-4.5 pl-4 text-body-sm leading-tight font-bold text-navy">
      <Image src={`/illustrations/about-hex-${hex}.svg`} alt="" width={14.3} height={12.35} />
      {children}
    </li>
  );
}

/** "Our Presence": a map of India and the campuses where the service runs, from the settings. */
export function PresenceSection({ text, locations }: PresenceSectionProps) {
  const headingId = useId();
  const { live, comingSoon } = splitLocations(locations);

  return (
    <section
      aria-labelledby={headingId}
      className="overflow-hidden bg-page-lavender py-12 md:py-25"
    >
      <Container className="flex flex-col gap-10 md:gap-18">
        <SectionHeading
          id={headingId}
          align="center"
          title={
            <>
              <strong>{text.titleBold}</strong> {text.titleRest}
            </>
          }
        />
        <div className="flex flex-col items-center gap-12 lg:-mx-1.5 lg:flex-row lg:justify-between lg:gap-16">
          <div className="flex w-full max-w-[647px] flex-col items-center gap-7">
            <IndiaMap markers={mapMarkers(live, text.mapPositions)} />
            <ul aria-label="Map legend" className="flex flex-wrap justify-center gap-4">
              {live.map((location) => (
                <LegendItem key={location.id} hex="live">
                  {`${text.liveTag} · ${campusName(location)}`}
                </LegendItem>
              ))}
              <LegendItem hex="soon">{text.comingSoonTitle}</LegendItem>
            </ul>
          </div>

          <div className="flex w-full max-w-110 flex-col gap-7 lg:mt-30 lg:self-start">
            <h3 className="text-heading font-bold text-navy md:text-heading-lg">
              <span className="block">{text.headingStart}</span>
              <span className="block text-coral">{text.headingHighlight}</span>
            </h3>
            <p className="text-body leading-6.5 text-muted">{text.text}</p>
            {live.length > 0 && (
              <ul className="flex flex-col gap-3">
                {live.map((location) => (
                  <li key={location.id}>
                    <CampusCard
                      name={campusName(location)}
                      description={text.liveDescription}
                      status="live"
                    />
                  </li>
                ))}
              </ul>
            )}
            {comingSoon.length > 0 && (
              <div className="flex flex-col gap-3.5">
                <p className="flex items-center gap-2 text-body-md leading-tight font-bold text-navy">
                  <span aria-hidden="true" className="size-2.5 rounded-full bg-lavender" />
                  {text.comingSoonTitle}
                </p>
                <ul className="flex flex-wrap gap-2">
                  {comingSoon.map((location) => (
                    <li
                      key={location.id}
                      className="rounded-full border border-lavender-line bg-white px-3 py-1.75 text-label leading-tight font-medium text-navy"
                    >
                      {location.name}
                    </li>
                  ))}
                </ul>
              </div>
            )}
            <div className="flex flex-col items-start gap-2.5">
              <p className="text-body-sm leading-tight text-muted">{text.notifyText}</p>
              <ButtonLink href={text.notifyAction.href} size="md">
                {text.notifyAction.label}
              </ButtonLink>
            </div>
          </div>
        </div>
      </Container>
    </section>
  );
}
