import type { ReactNode } from "react";
import NextLink from "next/link";
import { Icon } from "@/components/ui/icon";

function InfoCard({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-3 rounded-2xl bg-page p-6">
      <h2 className="text-lead leading-tight font-bold text-ink">{title}</h2>
      {children}
    </section>
  );
}

export type HoursRow = { id: string; days: string; times: string };

/** Support hours from the settings, with an extra row of text. */
export function SupportHoursCard({ title, rows }: { title: string; rows: readonly HoursRow[] }) {
  return (
    <InfoCard title={title}>
      <dl className="flex flex-col gap-3 text-body-sm leading-tight">
        {rows.map((row) => (
          <div key={row.id} className="flex justify-between gap-4">
            <dt className="font-medium text-muted">{row.days}</dt>
            <dd className="text-right font-bold text-navy">{row.times}</dd>
          </div>
        ))}
      </dl>
    </InfoCard>
  );
}

type VisitCardProps = {
  title: string;
  /** Lines of the address. */
  lines: readonly string[];
  mapPlaceholder: string;
};

/** The address, and a box where the map will go. */
export function VisitCard({ title, lines, mapPlaceholder }: VisitCardProps) {
  return (
    <InfoCard title={title}>
      <address className="text-body-sm leading-5.25 text-muted not-italic">
        {lines.map((line) => (
          <span key={line} className="block">
            {line}
          </span>
        ))}
      </address>
      {/* No map is loaded from another website yet: a labelled box shows where it goes. */}
      <div className="flex h-35 flex-col items-center justify-center gap-0.5 rounded-lg border-[1.5px] border-dashed border-lavender bg-lavender-faint">
        <Icon name="map-pin" size={28} className="text-coral" />
        <p className="text-label leading-tight font-medium text-muted">{mapPlaceholder}</p>
      </div>
    </InfoCard>
  );
}

export type QuickHelpLink = { label: string; href: string };

/** Links to the pages that answer common questions. */
export function QuickHelpCard({
  title,
  links,
}: {
  title: string;
  links: readonly QuickHelpLink[];
}) {
  return (
    <InfoCard title={title}>
      <ul className="flex flex-col gap-3">
        {links.map((link) => (
          <li key={link.label}>
            <NextLink
              href={link.href}
              className="flex items-center justify-between gap-4 rounded-xs py-1 text-body-md leading-tight font-bold text-navy underline-offset-4 hover:underline"
            >
              {link.label}
              <Icon name="chevron-right" size={18} className="text-coral" />
            </NextLink>
          </li>
        ))}
      </ul>
    </InfoCard>
  );
}
