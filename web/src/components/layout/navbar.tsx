import type { ReactNode } from "react";
import NextLink from "next/link";
import { ButtonLink } from "@/components/ui/button";
import { cn } from "@/lib/cn";
import { prefetchFor, routes } from "@/lib/routes";
import { AccountMenu } from "./account-menu";
import type { AccountProps } from "./account-menu-items";
import { Container } from "./container";
import { MobileMenu } from "./mobile-menu";
import { NavLinks } from "./nav-links";
import { NotificationLink } from "./notification-link";

export type NavbarProps = {
  /** Bottom of the mobile menu: `<MenuSocialLinks />`, passed in by a server component. */
  socialLinks: ReactNode;
  /** The logged-in student and what Logout does. Leave it out to show "Login / Sign up". */
  account?: AccountProps;
  /**
   * The login is still being checked: "Login / Sign up" keeps its place but is hidden, so a
   * logged-in student does not see it flash before the account menu.
   */
  accountPending?: boolean;
  /** Shows the bell. The number is hidden at 0. */
  notificationCount?: number;
  /** Default: site. dashboard has a white background and a line under it. */
  variant?: "site" | "dashboard";
};

export function Navbar({
  socialLinks,
  account,
  accountPending = false,
  notificationCount,
  variant = "site",
}: NavbarProps) {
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
          prefetch={prefetchFor(routes.home)}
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
          <div
            className={cn("max-lg:hidden", accountPending && !account && "invisible")}
            aria-hidden={(accountPending && !account) || undefined}
          >
            {account ? (
              <AccountMenu {...account} />
            ) : (
              <ButtonLink
                href={routes.login}
                prefetch={prefetchFor(routes.login)}
                variant="outline"
                size="sm"
              >
                Login / Sign up
              </ButtonLink>
            )}
          </div>
          <MobileMenu account={account}>{socialLinks}</MobileMenu>
        </div>
      </Container>
    </header>
  );
}
