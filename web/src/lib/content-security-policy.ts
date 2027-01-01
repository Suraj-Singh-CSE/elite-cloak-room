/*
 * The Content Security Policy of the website. src/proxy.ts sends it with every page, with a new
 * nonce each time. Next.js reads the nonce from the header and puts it on its own scripts, so only
 * scripts from this site that Next.js wrote can run.
 */

export type ContentSecurityPolicyOptions = {
  /** Random and new for every response: see `createNonce`. */
  nonce: string;
  /** `next dev` needs eval, inline styles and its websocket for reloading. */
  isDevelopment: boolean;
  /**
   * The origin of the backend API (NEXT_PUBLIC_API_URL, see lib/api/api-url.ts), such as
   * "https://api.elitecloakroom.com". It is the only other website the pages may connect to.
   */
  apiOrigin: string;
};

export function contentSecurityPolicy({
  nonce,
  isDevelopment,
  apiOrigin,
}: ContentSecurityPolicyOptions): string {
  const apiSource = new URL(apiOrigin).origin;
  const directives: [string, ...string[]][] = [
    ["default-src", "'self'"],
    // 'strict-dynamic' lets the scripts with the nonce load the other chunks of Next.js. Browsers
    // that know it ignore 'self'; older ones use it instead.
    [
      "script-src",
      "'self'",
      `'nonce-${nonce}'`,
      "'strict-dynamic'",
      ...(isDevelopment ? ["'unsafe-eval'"] : []),
    ],
    // Style sheets come from this site. In development, Next.js adds <style> elements without
    // the nonce, so inline styles are allowed there only.
    ["style-src", "'self'", ...(isDevelopment ? ["'unsafe-inline'"] : [`'nonce-${nonce}'`])],
    // next/image writes style="color:transparent" on every image, and a nonce cannot cover a style
    // attribute. Style attributes cannot run code, unlike scripts.
    ["style-src-attr", "'unsafe-inline'"],
    ["img-src", "'self'", "data:"],
    ["font-src", "'self'"],
    // The API for login and data (fetch), and in development the websocket of next dev.
    ["connect-src", "'self'", apiSource, ...(isDevelopment ? ["ws:"] : [])],
    ["object-src", "'none'"],
    ["base-uri", "'self'"],
    ["form-action", "'self'"],
    ["frame-ancestors", "'none'"],
    ...(isDevelopment ? [] : [["upgrade-insecure-requests"] as [string]]),
  ];
  return directives.map((directive) => directive.join(" ")).join("; ");
}

/** 128 random bits in Base64, as the CSP standard asks for. */
export function createNonce(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return btoa(String.fromCharCode(...bytes));
}
