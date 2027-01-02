import path from "node:path";
import type { NextConfig } from "next";
import { parseApiUrl } from "./src/lib/api/api-url";
import { parseStagingFlag, stagingRobots } from "./src/lib/staging";

// Stops the build with an explanation when NEXT_PUBLIC_API_URL is not a bare http(s) origin, or
// not https in a production build (except an API on this computer).
parseApiUrl(process.env.NEXT_PUBLIC_API_URL, {
  production: process.env.NODE_ENV === "production",
});

// Stops the build when STAGING is anything but "true", "false" or empty (src/lib/staging.ts).
const staging = parseStagingFlag(process.env.STAGING);

// Content-Security-Policy is added to every page by src/proxy.ts, because it has a new nonce each
// time. Strict-Transport-Security comes with the server.
const securityHeaders = [
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  { key: "X-Frame-Options", value: "DENY" },
  { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=()" },
  // The staging server is never indexed, also for files that are not pages (images, robots.txt).
  ...(staging ? [{ key: "X-Robots-Tag", value: stagingRobots }] : []),
];

const nextConfig: NextConfig = {
  reactStrictMode: true,
  poweredByHeader: false,
  // NEXT_OUTPUT=standalone (web/Dockerfile only) builds a small server with just the files it needs
  // for the Docker image; `npm run build` and `npm run start` stay as they are. The root of the
  // repository is traced, because node_modules and the settings package live there.
  ...(process.env.NEXT_OUTPUT === "standalone" && { output: "standalone" as const }),
  outputFileTracingRoot: path.join(import.meta.dirname, ".."),
  // Every page is rendered when it is requested, because of the nonce in the Content Security
  // Policy. These variables are still read when the site is built, as the documentation says, so
  // that the pages, the sitemap and robots.txt always agree.
  env: {
    SITE_URL: process.env.SITE_URL ?? "",
    SHOW_COMPONENT_SHEET: process.env.SHOW_COMPONENT_SHEET ?? "",
    // The address of the API, for the browser and for connect-src of the Content Security Policy.
    NEXT_PUBLIC_API_URL: process.env.NEXT_PUBLIC_API_URL ?? "",
    // "true" on the staging server: no page may be indexed (src/lib/staging.ts).
    STAGING: process.env.STAGING ?? "",
  },
  // Without these two settings, `next dev` writes extra instruction files into this folder.
  agentRules: false,
  experimental: { agentUpgrade: false },
  turbopack: {
    rules: {
      "*.css": { loaders: ["@tailwindcss/turbopack"], as: "*.css" },
    },
  },
  async headers() {
    return [{ source: "/:path*", headers: securityHeaders }];
  },
};

export default nextConfig;
