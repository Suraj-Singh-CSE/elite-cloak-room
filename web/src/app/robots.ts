import type { MetadataRoute } from "next";
import { siteUrl } from "@/config/site";
import { routes } from "@/lib/routes";

/** /robots.txt: search engines may read the public pages, but not the component sheet or the dashboard. */
export default function robots(): MetadataRoute.Robots {
  return {
    rules: {
      userAgent: "*",
      allow: "/",
      disallow: ["/component-sheet", routes.dashboard],
    },
    sitemap: new URL("/sitemap.xml", siteUrl).href,
  };
}
