import type { ReactNode } from "react";
import { Button, ButtonLink } from "@/components/ui/button";
import { cn } from "@/lib/cn";

export type ContactCardProps = {
  /** The icon on its small square. */
  icon: ReactNode;
  /** green for WhatsApp, lavender for the others. */
  iconTone?: "lavender" | "green";
  title: string;
  /** The number or address, from the settings file. */
  value: string;
  note?: string;
  action: {
    label: string;
    /** Left out while the detail is not known or not confirmed: the button cannot be used. */
    href?: string;
    variant: "outline" | "whatsapp";
    /** Read after the label of a button that cannot be used. */
    unavailableText: string;
  };
};

/** One way to reach the team: Call us, WhatsApp or Email. */
export function ContactCard({
  icon,
  iconTone = "lavender",
  title,
  value,
  note,
  action,
}: ContactCardProps) {
  return (
    <li className="flex flex-col items-start gap-3 rounded-2xl bg-white p-7 shadow-card">
      <span
        aria-hidden="true"
        className={cn(
          "flex rounded-lg p-3 text-coral",
          iconTone === "green" ? "bg-success-soft" : "bg-lavender-soft",
        )}
      >
        {icon}
      </span>
      <h2 className="text-title-sm leading-tight font-bold text-ink">{title}</h2>
      <p className="text-body leading-tight font-bold break-all text-navy">{value}</p>
      {note && <p className="text-body-sm leading-tight text-muted">{note}</p>}
      {action.href ? (
        <ButtonLink href={action.href} variant={action.variant} size="md" fullWidth>
          {action.label}
        </ButtonLink>
      ) : (
        <Button variant={action.variant} size="md" fullWidth disabled>
          {action.label}
          <span className="sr-only">, {action.unavailableText}</span>
        </Button>
      )}
    </li>
  );
}
