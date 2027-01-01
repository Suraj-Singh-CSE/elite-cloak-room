import type { Metadata } from "next";
import { businessName, siteUrl } from "@/config/site";
import { ogImage } from "./og-image";
import { isStaging } from "./staging";

export type PageMetadataOptions = {
  /** Shown as "Pricing | Elite Cloak Room". Leave it out on the home page to show only the name. */
  title?: string;
  /** One or two sentences for search results and link previews. */
  description: string;
  /** The page's address on this site, from `routes`: "/pricing". */
  path: string;
  /**
   * Keeps the page out of search results (`<meta name="robots" content="noindex, follow">`), for
   * pages such as sign-up that exist but are not worth finding. Such pages are also left out of the
   * sitemap: they are not in `sitemapRoutes`. On the staging server every page is kept out of
   * search results, with `noindex, nofollow`.
   */
  noindex?: boolean;
};

/**
 * Metadata for a public page: title, description, canonical address and Open Graph with the link
 * preview image, all with the address from SITE_URL. Use it as
 * `export const metadata = pageMetadata({ ... })`.
 */
export function pageMetadata({
  title,
  description,
  path,
  noindex = false,
}: PageMetadataOptions): Metadata {
  // "//" at the start would point to another website.
  if (!path.startsWith("/") || path.startsWith("//")) {
    throw new Error(`The path must start with a single "/", such as "/pricing", not "${path}"`);
  }
  const url = new URL(path, siteUrl).href;

  return {
    // Without a title, the page would have no <title> at all: a title of `undefined` replaces the
    // default of the root layout instead of falling back to it.
    title: title ?? { absolute: businessName },
    description,
    alternates: { canonical: url },
    openGraph: {
      type: "website",
      locale: "en_IN",
      siteName: businessName,
      title: title ? `${title} | ${businessName}` : businessName,
      description,
      url,
      images: [ogImage],
    },
    twitter: { card: "summary_large_image" },
    ...(noindex && { robots: { index: false, follow: true } }),
    ...(isStaging && { robots: { index: false, follow: false } }),
  };
}
