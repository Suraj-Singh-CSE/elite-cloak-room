import { expect, test } from "vitest";
import {
  builtRoutes,
  isCurrentPage,
  mainNavigation,
  prefetchFor,
  routes,
  sitemapRoutes,
} from "./routes";

test.each([
  ["/", "/", true],
  ["/pricing", "/", false],
  ["/pricing", "/pricing", true],
  ["/pricing/group", "/pricing", true],
  ["/pricing-old", "/pricing", false],
])("on %s, the link to %s is current: %s", (pathname, href, expected) => {
  expect(isCurrentPage(pathname, href)).toBe(expected);
});

test.each([
  ["/", "auto"],
  ["/pricing", "auto"],
  ["/pricing#faq", "auto"],
  ["/how-it-works?from=home", "auto"],
  ["/terms", "auto"],
  ["/items-we-cant-store", "auto"],
  ["/sign-up", "auto"],
  ["/sign-up?next=/book", "auto"],
  ["/welcome", "auto"],
  ["/login", "auto"],
  ["/login?next=/book", "auto"],
  ["/forgot-password", "auto"],
  ["/account/password", "auto"],
  ["/book", "auto"],
  ["/book/3f2b8c1e-0000-4000-8000-00000000b001/2", false],
  ["/dashboard", false],
  ["/dashboard/bookings", false],
  ["/pricing/group", false],
  ["/component-sheet", false],
  ["https://example.com/pricing", false],
  ["//example.com/pricing", false],
  ["mailto:hello@example.com", false],
  ["#faq", false],
] as const)("a link to %s has prefetch %s", (href, expected) => {
  expect(prefetchFor(href)).toBe(expected);
});

test("reads the page address of a link given as an object", () => {
  expect(prefetchFor({ pathname: routes.support })).toBe("auto");
  expect(prefetchFor({ pathname: routes.book })).toBe("auto");
  expect(prefetchFor({ pathname: routes.dashboard })).toBe(false);
  expect(prefetchFor({})).toBe(false);
});

test("every page in the main menu is built", () => {
  for (const { href } of mainNavigation) expect(builtRoutes.has(href)).toBe(true);
});

test("the dashboard pages do not count as built yet", () => {
  for (const href of [routes.dashboard, routes.bookings, routes.profile]) {
    expect(builtRoutes.has(href)).toBe(false);
  }
});

test("every page in the sitemap is built, but the account pages stay out of the sitemap", () => {
  for (const href of sitemapRoutes) expect(builtRoutes.has(href)).toBe(true);
  for (const href of [
    routes.signUp,
    routes.welcome,
    routes.login,
    routes.forgotPassword,
    routes.accountPassword,
    routes.book,
  ]) {
    expect(builtRoutes.has(href)).toBe(true);
    expect(sitemapRoutes.has(href)).toBe(false);
  }
});
