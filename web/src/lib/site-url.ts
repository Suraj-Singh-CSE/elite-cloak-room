/** Used when SITE_URL is not set, so that `npm run dev` and the tests work without settings. */
export const localSiteUrl = "http://localhost:3000";

/**
 * The website's address from SITE_URL, such as "https://elitecloakroom.com". It must be an http or
 * https address without a path, query or hash, because every page address is added to it.
 */
export function parseSiteUrl(value: string | undefined): URL {
  const text = value?.trim() || localSiteUrl;

  let url: URL;
  try {
    url = new URL(text);
  } catch {
    throw new Error(`SITE_URL must be a full address such as https://example.com, not "${text}"`);
  }
  if (url.protocol !== "https:" && url.protocol !== "http:") {
    throw new Error(`SITE_URL must start with https:// or http://, not "${text}"`);
  }
  if (url.pathname !== "/" || url.search || url.hash || url.username || url.password) {
    throw new Error(`SITE_URL must be only the address of the website, such as ${url.origin}`);
  }
  return new URL(url.origin);
}
