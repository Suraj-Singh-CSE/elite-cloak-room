/*
 * The address of the backend API. Kept free of "@/" imports, because next.config.ts checks it at
 * build time.
 */

/** Used when NEXT_PUBLIC_API_URL is not set: the backend of `npm run dev` on your own computer. */
export const localApiUrl = "http://localhost:8080";

const localHosts = new Set(["localhost", "127.0.0.1", "[::1]"]);

/**
 * The API's origin from NEXT_PUBLIC_API_URL, such as "https://api.elitecloakroom.com". It must be an
 * http or https address without a path, query, hash or user name, because the client adds
 * "/api/v1/…" to it and the Content Security Policy allows exactly this origin. A production build
 * needs https, except for an API on the same computer (`npm run build && npm run start` locally).
 */
export function parseApiUrl(
  value: string | undefined,
  { production = false }: { production?: boolean } = {},
): string {
  const text = value?.trim() || localApiUrl;

  let url: URL;
  try {
    url = new URL(text);
  } catch {
    throw new Error(
      `NEXT_PUBLIC_API_URL must be a full address such as https://api.example.com, not "${text}"`,
    );
  }
  if (url.protocol !== "https:" && url.protocol !== "http:") {
    throw new Error(`NEXT_PUBLIC_API_URL must start with https:// or http://, not "${text}"`);
  }
  if (url.pathname !== "/" || url.search || url.hash || url.username || url.password) {
    throw new Error(
      `NEXT_PUBLIC_API_URL must be only the address of the API, such as ${url.origin}`,
    );
  }
  // new URL() accepts "http://localhost:8080/" with the slash; a lone "?" or "#" leaves no trace.
  if (/[?#]/.test(text)) {
    throw new Error(
      `NEXT_PUBLIC_API_URL must be only the address of the API, such as ${url.origin}`,
    );
  }
  if (production && url.protocol === "http:" && !localHosts.has(url.hostname)) {
    throw new Error(`NEXT_PUBLIC_API_URL must use https:// in a production build, not "${text}"`);
  }
  return url.origin;
}
