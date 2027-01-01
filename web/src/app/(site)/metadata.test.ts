import type { Metadata } from "next";
import { expect, test } from "vitest";
import { localSiteUrl } from "@/lib/site-url";
import { builtRoutes, sitemapRoutes } from "@/lib/routes";
import * as about from "./about/page";
import * as accountPassword from "./account/password/page";
import * as forgotPassword from "./forgot-password/page";
import * as howItWorks from "./how-it-works/page";
import * as itemsWeCantStore from "./items-we-cant-store/page";
import * as login from "./login/page";
import * as home from "./page";
import * as pricing from "./pricing/page";
import * as privacy from "./privacy/page";
import * as refundPolicy from "./refund-policy/page";
import * as signUp from "./sign-up/page";
import * as support from "./support/page";
import * as terms from "./terms/page";
import * as welcome from "./welcome/page";
// The booking flow has its own layout, outside (site); its metadata is on the layout.
import * as book from "../book/layout";

const pages: Record<string, Metadata> = {
  "/": home.metadata,
  "/how-it-works": howItWorks.metadata,
  "/pricing": pricing.metadata,
  "/about": about.metadata,
  "/support": support.metadata,
  "/terms": terms.metadata,
  "/privacy": privacy.metadata,
  "/refund-policy": refundPolicy.metadata,
  "/items-we-cant-store": itemsWeCantStore.metadata,
  "/sign-up": signUp.metadata,
  "/welcome": welcome.metadata,
  "/login": login.metadata,
  "/forgot-password": forgotPassword.metadata,
  "/account/password": accountPassword.metadata,
  "/book": book.metadata,
};

test("this test covers every built page", () => {
  expect(Object.keys(pages).sort()).toEqual([...builtRoutes].sort());
});

test.each(Object.entries(pages))("%s may be indexed only if it is in the sitemap", (path, metadata) => {
  if (sitemapRoutes.has(path)) expect(metadata.robots).toBeUndefined();
  else expect(metadata.robots).toMatchObject({ index: false });
});

test.each(Object.entries(pages))("%s has a title and its own canonical address", (path, metadata) => {
  expect(metadata.title).toBeTruthy();
  expect(metadata.alternates?.canonical).toBe(new URL(path, localSiteUrl).href);
  expect(metadata.openGraph?.url).toBe(new URL(path, localSiteUrl).href);
});

test("every page has a description and its own title and description", () => {
  const all = Object.values(pages);
  const titles = all.map((metadata) => String(metadata.openGraph?.title));
  const descriptions = all.map((metadata) => metadata.description);
  for (const description of descriptions) expect(description).toMatch(/\S{3,}/);
  expect(new Set(titles).size).toBe(all.length);
  expect(new Set(descriptions).size).toBe(all.length);
});
