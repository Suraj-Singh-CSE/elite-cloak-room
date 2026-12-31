import type { NextConfig } from "next";

// Content-Security-Policy is added to every page by src/proxy.ts, because it has a new nonce each
// time. Strict-Transport-Security comes with the server.
const securityHeaders = [
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  { key: "X-Frame-Options", value: "DENY" },
  { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=()" },
];

const nextConfig: NextConfig = {
  reactStrictMode: true,
  poweredByHeader: false,
  // Every page is rendered when it is requested, because of the nonce in the Content Security
  // Policy. These variables are still read when the site is built, as the documentation says, so
  // that the pages, the sitemap and robots.txt always agree.
  env: {
    SITE_URL: process.env.SITE_URL ?? "",
    SHOW_COMPONENT_SHEET: process.env.SHOW_COMPONENT_SHEET ?? "",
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
