import type { ReactNode } from "react";

export type PageHeaderProps = {
  /** Small line above the heading. It is shown in capitals. */
  eyebrow: string;
  /** The page's <h1>. Wrap the coral part in <em>: Simple <em>pricing</em>. */
  title: ReactNode;
  lead?: ReactNode;
};

/** Lavender banner at the top of the public pages. */
export function PageHeader({ eyebrow, title, lead }: PageHeaderProps) {
  return (
    <div className="flex flex-col items-center gap-4 bg-lavender-soft px-gutter py-10 text-center md:pt-18 md:pb-14">
      <p className="text-label font-bold text-coral uppercase">{eyebrow}</p>
      <h1 className="text-heading font-bold text-balance text-ink md:text-display [&_em]:text-coral [&_em]:not-italic">
        {title}
      </h1>
      {lead && <p className="max-w-180 text-body text-muted md:text-lead">{lead}</p>}
    </div>
  );
}
