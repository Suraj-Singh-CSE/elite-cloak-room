import type { MetadataRoute } from "next";
import { siteUrl } from "@/config/site";
import { builtRoutes } from "@/lib/routes";

/**
 * /sitemap.xml: every public page that is built, with the address from SITE_URL. The component
 * sheet, the 404 page and the account and booking pages are not in `builtRoutes`.
 */
export default function sitemap(): MetadataRoute.Sitemap {
  return [...builtRoutes].map((path) => ({ url: new URL(path, siteUrl).href }));
}
