import type { ComponentProps } from "react";
import type NextLink from "next/link";
import { routes } from "./routes";
import { loginHref } from "./safe-next-path";

/*
 * Links to pages that need a login. Only pages a visitor can be sent to from the public site are
 * listed: "Book Now" goes to the login first, then continues the booking.
 */
const pagesNeedingLogin: ReadonlySet<string> = new Set([routes.book]);

function pathOf(href: string): string {
  return href.split(/[?#]/, 1)[0] ?? href;
}

/** Whether a link goes to a page that needs a login (and so should go through /login first). */
export function needsLogin(href: ComponentProps<typeof NextLink>["href"]): boolean {
  return typeof href === "string" && href.startsWith("/") && pagesNeedingLogin.has(pathOf(href));
}

/** Where such a link takes a visitor: `/book` becomes `/login?next=/book`. Other links stay. */
export function hrefForVisitor(href: string): string {
  return needsLogin(href) ? loginHref(href) : href;
}
