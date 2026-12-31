import { useId, type ReactNode } from "react";
import { ButtonLink } from "@/components/ui/button";

export type CtaAction = {
  label: string;
  href: string;
};

export type CtaBandProps = {
  /** Wrap the coral part in <em>: Ready to go home <em>light</em>? */
  title: ReactNode;
  /** Prices in it must come from the settings file. */
  text?: ReactNode;
  /** The coral button. */
  primaryAction: CtaAction;
  /** An optional outline button beside it. */
  secondaryAction?: CtaAction;
  /** Default: h2. */
  as?: "h2" | "h3";
};

/** Navy band near the end of a public page that asks the visitor to book. */
export function CtaBand({
  title,
  text,
  primaryAction,
  secondaryAction,
  as: Heading = "h2",
}: CtaBandProps) {
  const headingId = useId();

  return (
    <section
      aria-labelledby={headingId}
      className="flex flex-col items-center gap-5 bg-navy px-gutter py-14 text-center md:py-18"
    >
      <Heading
        id={headingId}
        className="text-heading-xs font-bold text-balance text-white md:text-display-sm [&_em]:text-coral [&_em]:not-italic"
      >
        {title}
      </Heading>
      {text && (
        <p className="max-w-180 text-body text-on-navy md:text-lead md:leading-tight">{text}</p>
      )}
      <div className="flex flex-wrap justify-center gap-4">
        <ButtonLink href={primaryAction.href} variant="accent" size="xl" className="min-w-55">
          {primaryAction.label}
        </ButtonLink>
        {secondaryAction && (
          <ButtonLink
            href={secondaryAction.href}
            variant="outline-on-navy"
            size="xl"
            className="min-w-55"
          >
            {secondaryAction.label}
          </ButtonLink>
        )}
      </div>
    </section>
  );
}
