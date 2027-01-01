import type { MetadataRoute } from "next";
import { siteUrl } from "@/config/site";
import { routes } from "@/lib/routes";
import { isStaging } from "@/lib/staging";

/**
 * /robots.txt: search engines may read the public pages, but not the component sheet or the
 * dashboard. On the staging server (STAGING=true) they may read nothing, and no sitemap is named.
 */
export default function robots(): MetadataRoute.Robots {
  if (isStaging) {
    return { rules: { userAgent: "*", disallow: "/" } };
  }
  return {
    rules: {
      userAgent: "*",
      allow: "/",
      disallow: ["/component-sheet", routes.dashboard],
    },
    sitemap: new URL("/sitemap.xml", siteUrl).href,
  };
}
