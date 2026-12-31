import type { ReactNode } from "react";
import NextLink from "next/link";
import {
  businessName,
  contact as siteContact,
  socialProfiles as siteSocialProfiles,
  type Contact,
  type SocialProfiles,
} from "@/config/site";
import { cn } from "@/lib/cn";
import { emailLink, phoneLink, whatsappLink } from "@/lib/contact-links";
import { linkTarget } from "@/lib/link-target";
import { mainNavigation, prefetchFor, routes } from "@/lib/routes";
import { Container } from "./container";
import { CurrentYear } from "./current-year";
import { SocialLinks } from "./social-links";

const legalLinks = [
  { label: "Terms", href: routes.terms },
  { label: "Privacy", href: routes.privacy },
  { label: "Refund & Cancellation", href: routes.refundPolicy },
];

/* The items have 4px of padding, which is part of the spacing in the design. */
const listClasses = "flex flex-col items-start text-body-sm font-medium";
const itemClasses = "inline-block py-1 leading-tight underline-offset-4";

function FooterLink({ href, children }: { href: string; children: ReactNode }) {
  return (
    <NextLink
      href={href}
      prefetch={prefetchFor(href)}
      className={cn(itemClasses, "hover:underline")}
    >
      {children}
    </NextLink>
  );
}

/** A link when there is a real address, plain text when the detail is still a placeholder. */
function ContactItem({ href, children }: { href?: string; children: ReactNode }) {
  if (!href) {
    return <span className={itemClasses}>{children}</span>;
  }
  return (
    <a href={href} {...linkTarget({ href })} className={cn(itemClasses, "hover:underline")}>
      {children}
    </a>
  );
}

function FooterHeading({ children }: { children: ReactNode }) {
  return <h2 className="text-lead leading-tight font-bold">{children}</h2>;
}

export type FooterProps = {
  /** Default: the details in packages/config/settings.json. */
  contact?: Contact;
  socialProfiles?: SocialProfiles;
};

export function Footer({
  contact = siteContact,
  socialProfiles = siteSocialProfiles,
}: FooterProps) {
  const year = new Date().getFullYear().toString();
  return (
    <footer className="bg-navy pt-10 pb-8 text-white xl:py-12.5">
      <Container>
        <div className="flex flex-col gap-8 xl:flex-row xl:justify-between xl:px-4">
          <div className="xl:w-55">
            <p className="text-title-sm leading-tight font-light">
              Elite <span className="font-black text-coral">Cloak</span> Room
            </p>
            <p className="mt-5 max-w-120 text-body-sm leading-normal">
              Discover easy, secure luggage storage with us. Schedule your pick-up date, and we’ll
              handle the rest and enjoy peace of mind while we keep your belongings safe
            </p>
          </div>

          {/* On large screens these join the row above. */}
          <div className="grid grid-cols-2 gap-x-4 gap-y-6 md:flex md:justify-between xl:contents">
            <nav aria-label="Explore">
              <FooterHeading>Explore</FooterHeading>
              <ul className={cn(listClasses, "mt-4 gap-0.5")}>
                {mainNavigation.map(({ label, href }) => (
                  <li key={href}>
                    <FooterLink href={href}>{label}</FooterLink>
                  </li>
                ))}
              </ul>
            </nav>

            <nav aria-label="Legal">
              <FooterHeading>Legal</FooterHeading>
              <ul className={cn(listClasses, "mt-4.75 gap-1")}>
                {legalLinks.map(({ label, href }) => (
                  <li key={href}>
                    <FooterLink href={href}>{label}</FooterLink>
                  </li>
                ))}
              </ul>
            </nav>

            <div className="col-span-2">
              <FooterHeading>Contact</FooterHeading>
              <ul className={cn(listClasses, "mt-4.75 gap-1")}>
                <li>
                  <ContactItem href={phoneLink(contact.phone)}>{contact.phone.text}</ContactItem>
                </li>
                <li>
                  <ContactItem href={whatsappLink(contact.whatsapp)}>
                    WhatsApp: {contact.whatsapp.text}
                  </ContactItem>
                </li>
                <li>
                  <ContactItem href={emailLink(contact.email)}>{contact.email.text}</ContactItem>
                </li>
              </ul>
            </div>

            <div className="col-span-2">
              <FooterHeading>Social Media</FooterHeading>
              <SocialLinks
                profiles={socialProfiles}
                whatsapp={contact.whatsapp}
                className="mt-5"
              />
            </div>
          </div>
        </div>

        <div className="mt-8 flex flex-col-reverse items-center gap-2 border-t border-line-on-navy pt-8 md:flex-row md:justify-between xl:mt-16.5 xl:pt-7.25">
          <p className="text-label leading-tight text-on-navy-muted">
            © <CurrentYear builtIn={year} /> {businessName}. All rights reserved.
          </p>
          <p className="text-title-sm leading-tight font-light">
            Elite<span className="font-black text-coral">Cloak</span>Room
            <span className="font-black">.com</span>
          </p>
        </div>
      </Container>
    </footer>
  );
}
