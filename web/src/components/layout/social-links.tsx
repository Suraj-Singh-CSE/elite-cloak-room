import type { ReactNode } from "react";
import { BrandIcon, type BrandIconName } from "@/components/ui/brand-icon";
import type { Contact, SocialProfiles } from "@/config/site";
import { cn } from "@/lib/cn";
import { whatsappLink } from "@/lib/contact-links";
import { linkTarget } from "@/lib/link-target";

type SocialLinksProps = {
  profiles: SocialProfiles;
  whatsapp: Contact["whatsapp"];
  /** md (default) is 50px, for the footer. sm is 40px, for the mobile menu. */
  size?: "md" | "sm";
  className?: string;
};

/** Social media icons. One without an address is a picture only: no link, not read out. */
export function SocialLinks({ profiles, whatsapp, size = "md", className }: SocialLinksProps) {
  const items: { name: BrandIconName; label: string; href?: string | null }[] = [
    { name: "facebook", label: "Facebook", href: profiles.facebook },
    { name: "x", label: "X", href: profiles.x },
    { name: "whatsapp", label: "WhatsApp", href: whatsappLink(whatsapp) },
    { name: "instagram", label: "Instagram", href: profiles.instagram },
  ];
  const circleClasses = cn(
    "flex items-center justify-center rounded-full bg-subtle",
    size === "md" ? "size-12.5" : "size-10",
  );

  return (
    <ul className={cn("flex", size === "md" ? "gap-3.5 xl:gap-5" : "gap-2.75", className)}>
      {items.map(({ name, label, href }) => {
        const icon: ReactNode = <BrandIcon name={name} size={size === "md" ? 30 : 24} />;
        return href ? (
          <li key={name}>
            <a
              href={href}
              {...linkTarget({ href })}
              aria-label={`${label} (opens in a new tab)`}
              className={cn(circleClasses, "transition-colors hover:bg-lavender-soft")}
            >
              {icon}
            </a>
          </li>
        ) : (
          <li key={name} aria-hidden="true" className={circleClasses}>
            {icon}
          </li>
        );
      })}
    </ul>
  );
}
