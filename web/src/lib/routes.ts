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
  signUp: "/sign-up",
  welcome: "/welcome",
  forgotPassword: "/forgot-password",
  /** TEMPORARY: the change-password pop-up (D17) until the profile page exists (Phase 4). */
  accountPassword: "/account/password",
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
 * The public pages that search engines may index. The sitemap lists exactly these. Every one of them
 * is also in `builtRoutes`.
 */
export const sitemapRoutes: ReadonlySet<string> = new Set([
  routes.home,
  routes.howItWorks,
  routes.pricing,
  routes.about,
  routes.support,
  routes.terms,
  routes.privacy,
  routes.refundPolicy,
  routes.itemsWeCantStore,
]);

/**
 * The pages that exist, so links to them are preloaded. When a page is built, add its address here;
 * until then, links to it are not preloaded, because that would only load a 404. A page that should
 * not be found in search engines (with `noindex` in `pageMetadata`) goes only here, not in
 * `sitemapRoutes`, like sign-up, "Welcome", the login, "Forgot password" and the booking flow (/book;
 * the addresses below it hold a booking's id and are never linked to from the public pages).
 */
export const builtRoutes: ReadonlySet<string> = new Set([
  ...sitemapRoutes,
  routes.signUp,
  routes.welcome,
  routes.login,
  routes.forgotPassword,
  routes.accountPassword,
  routes.book,
]);

/** The page address of a link on this site, without "?" and "#": "/pricing#faq" is "/pricing". */
function pagePath(href: string | { pathname?: string | null }): string | undefined {
  const text = typeof href === "string" ? href : (href.pathname ?? "");
  // Only addresses on this site: not "https://…", "//…", "mailto:…" or "#faq".
  if (!text.startsWith("/") || text.startsWith("//")) return undefined;
  return text.split(/[?#]/, 1)[0];
}

/**
 * The `prefetch` value for a link: "auto" (Next.js preloads the page when the link is visible) for
 * pages in `builtRoutes`, false for everything else. Shared links and buttons use it by default.
 */
export function prefetchFor(href: string | { pathname?: string | null }): "auto" | false {
  const path = pagePath(href);
  return path !== undefined && builtRoutes.has(path) ? "auto" : false;
}

/** True on the page itself and on pages below it: /pricing also matches /pricing/group. */
export function isCurrentPage(pathname: string, href: string): boolean {
  return pathname === href || (href !== routes.home && pathname.startsWith(`${href}/`));
}
