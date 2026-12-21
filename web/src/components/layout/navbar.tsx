import NextLink from "next/link";
import { ButtonLink } from "@/components/ui/button";
import { contact, socialProfiles } from "@/config/site";
import { cn } from "@/lib/cn";
import { menuPrefetch, routes } from "@/lib/routes";
import { AccountMenu } from "./account-menu";
import type { AccountProps } from "./account-menu-items";
import { Container } from "./container";
import { MobileMenu } from "./mobile-menu";
import { NavLinks } from "./nav-links";
import { NotificationLink } from "./notification-link";
import { SocialLinks } from "./social-links";

export type NavbarProps = {
  /** The logged-in student and what Logout does. Leave it out to show "Login / Sign up". */
  account?: AccountProps;
  /** Shows the bell. The number is hidden at 0. */
  notificationCount?: number;
  /** Default: site. dashboard has a white background and a line under it. */
  variant?: "site" | "dashboard";
};

export function Navbar({ account, notificationCount, variant = "site" }: NavbarProps) {
  return (
    <header
      className={cn(
        "py-4.5 lg:pt-12.5 lg:pb-0",
        variant === "dashboard" && "border-b border-divider bg-white lg:h-25",
      )}
    >
      <Container className="flex items-center justify-between gap-3.5 lg:gap-10">
        <NextLink
          href={routes.home}
          prefetch={menuPrefetch}
          className="text-title-sm leading-tight font-bold whitespace-nowrap text-coral lg:min-w-48.5 lg:text-title-lg"
        >
          Elite Cloak Room
        </NextLink>

        <NavLinks className="max-lg:hidden" />

        <div className="relative flex items-center gap-3.5">
          {account && notificationCount !== undefined && (
            // Out of the flow on large screens, so that the bell does not move the menu links.
            <div className="lg:absolute lg:right-full lg:mr-3.5">
              <NotificationLink count={notificationCount} />
            </div>
          )}
          <div className="max-lg:hidden">
            {account ? (
              <AccountMenu {...account} />
            ) : (
              <ButtonLink href={routes.login} prefetch={menuPrefetch} variant="outline" size="sm">
                Login / Sign up
              </ButtonLink>
            )}
          </div>
          <MobileMenu account={account}>
            <SocialLinks
              profiles={socialProfiles}
              whatsapp={contact.whatsapp}
              size="sm"
              className="justify-center pt-3"
            />
          </MobileMenu>
        </div>
      </Container>
    </header>
  );
}
