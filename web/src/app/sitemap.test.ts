import { expect, test, vi } from "vitest";
import { localSiteUrl } from "@/lib/site-url";
import robots from "./robots";
import sitemap from "./sitemap";

// The tests run without SITE_URL, so the address is the local one.

test("the sitemap lists every public page, with full addresses", () => {
  expect(sitemap().map(({ url }) => url)).toEqual([
    `${localSiteUrl}/`,
    `${localSiteUrl}/how-it-works`,
    `${localSiteUrl}/pricing`,
    `${localSiteUrl}/about`,
    `${localSiteUrl}/support`,
    `${localSiteUrl}/terms`,
    `${localSiteUrl}/privacy`,
    `${localSiteUrl}/refund-policy`,
    `${localSiteUrl}/items-we-cant-store`,
  ]);
});

test("the sitemap leaves out the component sheet and pages that are not built", () => {
  const urls = sitemap().map(({ url }) => new URL(url).pathname);
  for (const path of [
    "/component-sheet",
    "/sign-up",
    "/welcome",
    "/login",
    "/forgot-password",
    "/account/password",
    "/book",
    "/dashboard",
    "/404",
  ]) {
    expect(urls).not.toContain(path);
  }
});

test("robots.txt allows the site, keeps crawlers out of the sheet and the dashboard", () => {
  expect(robots()).toEqual({
    rules: { userAgent: "*", allow: "/", disallow: ["/component-sheet", "/dashboard"] },
    sitemap: `${localSiteUrl}/sitemap.xml`,
  });
});

test("both use the address in SITE_URL", async () => {
  vi.stubEnv("SITE_URL", "https://elitecloakroom.example");
  vi.resetModules();
  try {
    const { default: liveSitemap } = await import("./sitemap");
    const { default: liveRobots } = await import("./robots");
    expect(liveSitemap()[0]?.url).toBe("https://elitecloakroom.example/");
    expect(liveRobots().sitemap).toBe("https://elitecloakroom.example/sitemap.xml");
  } finally {
    vi.unstubAllEnvs();
    vi.resetModules();
  }
});

test("a staging build keeps every crawler out and lists no page", async () => {
  vi.stubEnv("STAGING", "true");
  vi.stubEnv("SITE_URL", "https://203-0-113-10.sslip.io");
  vi.resetModules();
  try {
    const { default: stagingSitemap } = await import("./sitemap");
    const { default: stagingRobots } = await import("./robots");
    expect(stagingSitemap()).toEqual([]);
    expect(stagingRobots()).toEqual({ rules: { userAgent: "*", disallow: "/" } });
  } finally {
    vi.unstubAllEnvs();
    vi.resetModules();
  }
});
