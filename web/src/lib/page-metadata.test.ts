import { expect, test } from "vitest";
import { businessName } from "@/config/site";
import { pageMetadata } from "./page-metadata";
import { routes } from "./routes";
import { ogImage } from "./og-image";
import { localSiteUrl } from "./site-url";

// The tests run without SITE_URL, so the address is the local one.

test("gives the page a canonical address and Open Graph on the site's address", () => {
  const metadata = pageMetadata({
    title: "Pricing",
    description: "Plans from one price.",
    path: routes.pricing,
  });
  expect(metadata.title).toBe("Pricing");
  expect(metadata.description).toBe("Plans from one price.");
  expect(metadata.alternates?.canonical).toBe(`${localSiteUrl}/pricing`);
  expect(metadata.openGraph).toMatchObject({
    type: "website",
    locale: "en_IN",
    siteName: businessName,
    title: `Pricing | ${businessName}`,
    description: "Plans from one price.",
    url: `${localSiteUrl}/pricing`,
  });
});

test("the home page shows only the business name", () => {
  const metadata = pageMetadata({ description: "Luggage storage.", path: routes.home });
  expect(metadata.title).toEqual({ absolute: businessName });
  expect(metadata.alternates?.canonical).toBe(`${localSiteUrl}/`);
  expect(metadata.openGraph?.title).toBe(businessName);
});

test("refuses a path that could lead to another website", () => {
  expect(() => pageMetadata({ description: "x", path: "pricing" })).toThrow(/single "\/"/);
  expect(() => pageMetadata({ description: "x", path: "//example.com" })).toThrow(/single "\/"/);
  expect(() => pageMetadata({ description: "x", path: "https://example.com" })).toThrow();
});

test("every page shows the link preview image", () => {
  const metadata = pageMetadata({ title: "About", description: "Who we are.", path: routes.about });
  expect(metadata.openGraph?.images).toEqual([ogImage]);
  expect(metadata.twitter).toEqual({ card: "summary_large_image" });
  expect(ogImage).toMatchObject({ url: "/opengraph-image", width: 1200, height: 630 });
});

test("public pages may be indexed; noindex keeps a page out of search results", () => {
  expect(pageMetadata({ description: "x", path: routes.pricing }).robots).toBeUndefined();
  expect(pageMetadata({ description: "x", path: routes.signUp, noindex: true }).robots).toEqual({
    index: false,
    follow: true,
  });
});
