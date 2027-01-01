import type { MetadataRoute } from "next";
import { siteUrl } from "@/config/site";
import { sitemapRoutes } from "@/lib/routes";

/**
 * /sitemap.xml: every public page that search engines may index (`sitemapRoutes`), with the address
 * from SITE_URL. The component sheet, the 404 page, the account pages (sign-up, welcome, which are
 * `noindex`) and the booking pages are not in it.
 */
export default function sitemap(): MetadataRoute.Sitemap {
  return [...sitemapRoutes].map((path) => ({ url: new URL(path, siteUrl).href }));
}
