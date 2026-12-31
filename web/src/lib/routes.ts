/** Every page address on the site. */
export const routes = {
  home: "/",
  howItWorks: "/how-it-works",
  pricing: "/pricing",
  about: "/about",
  support: "/support",
  terms: "/terms",
  privacy: "/privacy",
  refundPolicy: "/refund-policy",
  itemsWeCantStore: "/items-we-cant-store",
  login: "/login",
  book: "/book",
  dashboard: "/dashboard",
  bookings: "/dashboard/bookings",
  notifications: "/dashboard/notifications",
  profile: "/dashboard/profile",
  dashboardSupport: "/dashboard/support",
} as const;

/** The main menu, also used in the mobile menu and the footer. */
export const mainNavigation = [
  { label: "Home", href: routes.home },
  { label: "How it works", href: routes.howItWorks },
  { label: "Pricing", href: routes.pricing },
  { label: "About Us", href: routes.about },
  { label: "Support", href: routes.support },
] as const;

/**
 * The `prefetch` value for links in the navbar and footer. Off, because most of these pages do not
 * exist yet and loading them early only causes 404 errors. Set it to "auto" once they are built.
 */
export const menuPrefetch: false | "auto" = false;

/** True on the page itself and on pages below it: /pricing also matches /pricing/group. */
export function isCurrentPage(pathname: string, href: string): boolean {
  return pathname === href || (href !== routes.home && pathname.startsWith(`${href}/`));
}
