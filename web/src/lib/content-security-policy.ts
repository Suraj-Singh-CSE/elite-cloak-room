/*
 * The Content Security Policy of the website. src/proxy.ts sends it with every page, with a new
 * nonce each time. Next.js reads the nonce from the header and puts it on its own scripts, so only
 * scripts from this site that Next.js wrote can run.
 *
 * One outside service is allowed: Razorpay's Standard Checkout (step 5 of the booking flow, part
 * 3.7). See `razorpay` below and docs/security.md, "The website today".
 */

/**
 * Razorpay's Standard Checkout: the script `https://checkout.razorpay.com/v1/checkout.js` and the
 * payment window it opens as an iframe from api.razorpay.com (and from checkout.razorpay.com, the
 * script's own host). Everything else Razorpay loads (card forms, bank pages, its own calls and images) runs
 * inside that iframe, under Razorpay's own policy, so nothing is added to connect-src or img-src.
 *
 * With 'strict-dynamic', browsers that know it ignore host names in script-src: the checkout script
 * runs because the booking flow's own (nonce'd) code adds it, and it carries the page's nonce too
 * (app/book/_steps/pay/razorpay.ts). The host stays in the list for browsers without
 * 'strict-dynamic'. It is on every page, because a policy belongs to the document: a student who
 * opens the flow from another page of the site keeps that page's policy.
 */
export const razorpay = {
  script: "https://checkout.razorpay.com",
  frames: ["https://api.razorpay.com", "https://checkout.razorpay.com"],
} as const;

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
      razorpay.script,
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
    // Razorpay's payment window. 'self' keeps what default-src allowed before.
    ["frame-src", "'self'", ...razorpay.frames],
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
