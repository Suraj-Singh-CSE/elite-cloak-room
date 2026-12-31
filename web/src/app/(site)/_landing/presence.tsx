import type { ReactNode } from "react";
import Image from "next/image";
import type { Settings } from "@elite-cloak-room/config";
import { CampusCard } from "@/components/sections/campus-card";
import { PageSection } from "@/components/sections/page-section";
import { ButtonLink } from "@/components/ui/button";
import { Icon } from "@/components/ui/icon";
import { landingPresence } from "@/content/landing";
import { locationName, type NotifyTarget } from "./landing-data";

type Location = Settings["locations"][number];

/*
 * Where a live campus's marker is on the map, in % of the map's width and height. The map is a
 * picture, so the settings cannot place new campuses on it; add them here when the map changes.
 */
const mapMarkers: Record<string, { left: string; top: string }> = {
  lpu: { left: "left-[29.95%]", top: "top-[17.94%]" },
};

export type LandingPresenceProps = {
  live: readonly Location[];
  comingSoon: readonly Location[];
  /** Where "Notify me" goes: there is no sign-up form yet. */
  notify: NotifyTarget;
};

/** Figma: "Our Presence — Option 1 (map + panel)", frame 2115:28. */
export function LandingPresence({ live, comingSoon, notify: target }: LandingPresenceProps) {
  const { title, heading, notify } = landingPresence;
  const marked = live.find((location) => location.id in mapMarkers);
  const marker = marked && mapMarkers[marked.id];

  return (
    <PageSection
      background="lavender"
      spacing="lg"
      heading={{
        title: (
          <>
            <strong>{title.bold}</strong> {title.rest}
          </>
        ),
        align: "center",
      }}
    >
      <div className="flex flex-col items-center gap-12 md:mt-10 xl:-mx-1.5 xl:flex-row xl:justify-between">
        <div className="flex w-full max-w-161.75 shrink-0 flex-col items-center gap-7">
          {/* Figma node 2115:3135; the hexagons are exported to landing-india-map.svg. */}
          <div className="relative aspect-[647/736] w-full">
            <Image
              src="/illustrations/landing-india-map.svg"
              alt={landingPresence.mapAlt}
              width={779}
              height={909}
              unoptimized
              className="absolute -top-[1.36%] -left-[10.2%] w-[120.47%] max-w-none"
            />
            {marked && marker && (
              <MapTooltip
                name={marked.name}
                status={landingPresence.liveLegend}
                className={`${marker.left} ${marker.top}`}
              />
            )}
          </div>
          <ul className="flex flex-wrap justify-center gap-4">
            {live.map((location) => (
              <LegendPill key={location.id} tone="live">
                {landingPresence.liveLegend} · {locationName(location)}
              </LegendPill>
            ))}
            <LegendPill tone="soon">{landingPresence.comingSoon}</LegendPill>
          </ul>
        </div>

        <div className="flex w-full max-w-110 flex-col gap-7">
          <h3 className="text-heading-xs font-bold text-navy md:text-heading-lg">
            <span className="block">{heading.first}</span>
            <span className="block text-coral">{heading.second}</span>
          </h3>
          <p className="text-body text-muted">{landingPresence.text}</p>

          <ul className="flex flex-col gap-3">
            {live.map((location) => (
              <li key={location.id}>
                <CampusCard
                  name={locationName(location)}
                  description={landingPresence.liveDescription}
                  status="live"
                />
              </li>
            ))}
          </ul>

          {comingSoon.length > 0 && (
            <div className="flex flex-col gap-3.5">
              <p className="flex items-center gap-2 text-body-md font-bold text-navy">
                <span aria-hidden="true" className="size-2.5 rounded-full bg-lavender" />
                {landingPresence.comingSoon}
              </p>
              <ul className="flex flex-wrap gap-2">
                {comingSoon.map((location) => (
                  <li
                    key={location.id}
                    className="rounded-full border border-lavender-line bg-white px-3 py-1.75 text-label font-medium text-navy"
                  >
                    {location.city}
                  </li>
                ))}
              </ul>
            </div>
          )}

          <div className="flex flex-col gap-2.5">
            <p className="text-body-sm text-muted">{notify.question}</p>
            <div className="flex flex-wrap items-center gap-2 rounded-lg bg-white p-2 shadow-card">
              <p className="flex min-w-0 flex-1 items-center gap-2.5 px-2 text-body-sm font-medium text-ink">
                <Icon name="message" size={18} className="text-coral" />
                {notify.statement}
              </p>
              <ButtonLink
                href={target.href}
                size="md"
                aria-label={notify.actionLabel[target.destination]}
              >
                {notify.action}
              </ButtonLink>
            </div>
          </div>
        </div>
      </div>
    </PageSection>
  );
}

/** The card beside the live campus's marker on the map. */
function MapTooltip({
  name,
  status,
  className,
}: {
  name: string;
  status: string;
  className: string;
}) {
  return (
    <div aria-hidden="true" className={`absolute flex items-center ${className}`}>
      <span className="size-0 border-y-10 border-r-17 border-y-transparent border-r-white" />
      <span className="-ml-0.5 flex items-center gap-2 rounded-sm bg-white p-2 pr-3 shadow-card">
        <span className="flex size-6.5 items-center justify-center rounded-sm bg-coral text-white">
          <Icon name="truck" size={16} />
        </span>
        <span className="flex flex-col">
          <span className="text-micro text-faint">{name}</span>
          <span className="text-caption font-bold text-ink">{status}</span>
        </span>
      </span>
    </div>
  );
}

function LegendPill({ tone, children }: { tone: "live" | "soon"; children: ReactNode }) {
  return (
    <li className="flex items-center gap-2.5 rounded-full bg-white py-3 pr-4.5 pl-4 text-body-sm font-bold text-navy">
      <Image
        src={
          tone === "live"
            ? "/illustrations/landing-hex-live.svg"
            : "/illustrations/landing-hex-soon.svg"
        }
        alt=""
        width={14}
        height={12}
        unoptimized
      />
      {children}
    </li>
  );
}
