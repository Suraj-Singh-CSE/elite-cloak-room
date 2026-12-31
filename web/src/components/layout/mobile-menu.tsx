"use client";

import { useEffect, useRef, type ReactNode } from "react";
import NextLink from "next/link";
import { usePathname } from "next/navigation";
import { ButtonLink } from "@/components/ui/button";
import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";
import { isCurrentPage, mainNavigation, prefetchFor, routes } from "@/lib/routes";
import { AccountMenuItems, type AccountProps } from "./account-menu-items";

type MobileMenuProps = {
  /** Set when the student is logged in. */
  account?: AccountProps;
  /** Shown at the bottom, for the social media icons. */
  children?: ReactNode;
};

const iconButtonClasses =
  "flex size-11 shrink-0 cursor-pointer items-center justify-center rounded-sm border border-line bg-white text-navy transition-colors hover:bg-page";

/** Menu button and full-screen menu for phones and tablets. */
export function MobileMenu({ account, children }: MobileMenuProps) {
  // The browser's own modal dialog keeps the focus inside, closes on Escape and returns the focus
  // to the menu button. The page behind it does not scroll; see globals.css.
  const dialogRef = useRef<HTMLDialogElement>(null);
  const pathname = usePathname();

  // Close when the page changes with the browser's back button.
  useEffect(() => dialogRef.current?.close(), [pathname]);

  // Close when the screen becomes wide enough for the normal navbar (Tailwind's lg).
  useEffect(() => {
    const largeScreen = window.matchMedia("(min-width: 64rem)");
    const close = () => dialogRef.current?.close();
    largeScreen.addEventListener("change", close);
    return () => largeScreen.removeEventListener("change", close);
  }, []);

  return (
    <div className="lg:hidden">
      <button
        type="button"
        aria-label="Open menu"
        aria-haspopup="dialog"
        onClick={() => dialogRef.current?.showModal()}
        className={iconButtonClasses}
      >
        <Icon name="menu" />
      </button>

      <dialog
        ref={dialogRef}
        aria-label="Menu"
        onClick={(event) => {
          // Every link and button in the menu closes it.
          if ((event.target as Element).closest("a, button")) event.currentTarget.close();
        }}
        className="h-dvh max-h-none w-full max-w-none flex-col overflow-y-auto overscroll-contain bg-white px-gutter pb-6 text-ink open:flex"
      >
        <div className="flex shrink-0 items-center justify-between py-4.5">
          <span className="text-title-sm leading-tight font-bold text-coral">Elite Cloak Room</span>
          <button type="button" aria-label="Close menu" className={iconButtonClasses}>
            <Icon name="x" size={28} />
          </button>
        </div>

        <nav aria-label="Main" className="mt-3">
          <ul>
            {mainNavigation.map(({ label, href }) => {
              const isCurrent = isCurrentPage(pathname, href);
              return (
                <li key={href} className="border-b border-divider">
                  <NextLink
                    href={href}
                    prefetch={prefetchFor(href)}
                    aria-current={isCurrent ? "page" : undefined}
                    className={cn(
                      "flex items-center gap-2.5 py-4.5 text-title-sm leading-tight",
                      isCurrent ? "font-bold text-coral" : "font-medium text-navy",
                    )}
                  >
                    {isCurrent && (
                      <span aria-hidden="true" className="h-5 w-1 rounded-full bg-coral" />
                    )}
                    {label}
                    <Icon name="chevron-right" size={20} className="ml-auto text-muted" />
                  </NextLink>
                </li>
              );
            })}
          </ul>
        </nav>

        {account && (
          <section aria-label="Your account" className="mt-6">
            <AccountMenuItems {...account} roomy />
          </section>
        )}

        <div className="mt-auto flex flex-col gap-3 pt-6">
          <ButtonLink href={routes.book} prefetch={prefetchFor(routes.book)} fullWidth>
            Book Now
          </ButtonLink>
          {!account && (
            <ButtonLink
              href={routes.login}
              prefetch={prefetchFor(routes.login)}
              variant="outline"
              fullWidth
            >
              Login / Sign up
            </ButtonLink>
          )}
          {children}
        </div>
      </dialog>
    </div>
  );
}
