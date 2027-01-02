import type { MetadataRoute } from "next";
import { siteUrl } from "@/config/site";
import { sitemapRoutes } from "@/lib/routes";
import { isStaging } from "@/lib/staging";

/**
 * /sitemap.xml: every public page that search engines may index (`sitemapRoutes`), with the address
 * from SITE_URL. The component sheet, the 404 page, the account pages (sign-up, welcome, which are
 * `noindex`) and the booking pages are not in it. On the staging server it is empty.
 */
export default function sitemap(): MetadataRoute.Sitemap {
  if (isStaging) {
    return [];
  }
  return [...sitemapRoutes].map((path) => ({ url: new URL(path, siteUrl).href }));
}
