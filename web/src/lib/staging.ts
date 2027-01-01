/*
 * Whether this build is the staging website. Kept free of "@/" imports, because next.config.ts checks
 * it at build time.
 */

/**
 * STAGING from the environment when the site is built: "true" for the staging server, empty or
 * "false" everywhere else. Anything else stops the build, so that a typo such as "yes" never lets
 * search engines index a test server.
 */
export function parseStagingFlag(value: string | undefined): boolean {
  const text = value?.trim() ?? "";
  if (text === "" || text === "false") {
    return false;
  }
  if (text === "true") {
    return true;
  }
  throw new Error(`STAGING must be "true", "false" or empty, not "${text}"`);
}

/**
 * True on the staging server. Every page then asks search engines not to index it, robots.txt
 * disallows everything and the sitemap is empty. Read when the site is built.
 */
export const isStaging: boolean = parseStagingFlag(process.env.STAGING);

/** The header and meta value that keeps a staging page out of search results. */
export const stagingRobots = "noindex, nofollow";
