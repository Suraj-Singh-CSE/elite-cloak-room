/*
 * Optional forwarding of /api/* from the website to the API, on the server (API_UPSTREAM_URL).
 *
 * The browser talks to one origin only, the website's: the refresh cookie (SameSite=Strict, Path
 * /api/v1/auth) and the Origin check of the API then work even where the website and the API have
 * addresses of different sites, such as two *.onrender.com names. On the Oracle VM Caddy sends
 * /api/* to the API itself, and on your own computer the browser calls the API directly, so
 * API_UPSTREAM_URL stays empty there and nothing of this runs. See docs/deployment-contract.md.
 *
 * The request is passed on as it came (method, path, query, the raw body for the signature of
 * Razorpay's webhook, Origin, Cookie, Authorization), and the answer as it went (status, Set-Cookie,
 * headers, body), without caching. Headers of the platform in front of the website (X-Forwarded-*,
 * Cloudflare's) are not passed on: the API ignores them anyway (docs/security.md).
 */

/** Hosts of this computer, for which http:// is allowed (like NEXT_PUBLIC_API_URL). */
const loopbackHosts = new Set(["localhost", "127.0.0.1", "[::1]"]);

/**
 * The API's origin from API_UPSTREAM_URL, or undefined when it is empty. It must be a bare origin
 * (no path, query, hash, user name or password), and https:// except in development or for this
 * computer.
 */
export function parseApiUpstream(
  value: string | undefined,
  { development = false }: { development?: boolean } = {},
): string | undefined {
  const text = value?.trim() ?? "";
  if (text === "") return undefined;

  let url: URL;
  try {
    url = new URL(text);
  } catch {
    throw new Error("API_UPSTREAM_URL must be a full address such as https://api.example.com");
  }
  if (url.username || url.password) {
    // The value is never repeated: it would hold a password.
    throw new Error("API_UPSTREAM_URL must not contain a user name or a password");
  }
  if (url.protocol !== "https:" && url.protocol !== "http:") {
    throw new Error("API_UPSTREAM_URL must start with https://");
  }
  if (url.pathname !== "/" || url.search || url.hash || /[?#]/.test(text)) {
    throw new Error(`API_UPSTREAM_URL must be only the address of the API, such as ${url.origin}`);
  }
  if (url.protocol === "http:" && !development && !loopbackHosts.has(url.hostname)) {
    throw new Error(`API_UPSTREAM_URL must use https://, not ${url.origin}`);
  }
  return url.origin;
}

/** Headers of the browser that the API reads or may read. Anything else stays here. */
const forwardedRequestHeaders = [
  "accept",
  "accept-language",
  "authorization",
  "content-type",
  "cookie",
  "if-match",
  "if-none-match",
  "origin",
  "referer",
  "sec-fetch-dest",
  "sec-fetch-mode",
  "sec-fetch-site",
  "user-agent",
  "x-razorpay-event-id",
  "x-razorpay-signature",
  "x-request-id",
];

/**
 * Headers of the answer that belong to one connection, describe a body that fetch has already
 * decoded, or come from the platform in front of the API.
 */
const droppedResponseHeaders = new Set([
  "alt-svc",
  "cf-cache-status",
  "cf-ray",
  "connection",
  "content-encoding",
  "content-length",
  "keep-alive",
  "nel",
  "proxy-authenticate",
  "report-to",
  "rndr-id",
  "server",
  "set-cookie",
  "trailer",
  "transfer-encoding",
  "upgrade",
  "via",
  "x-render-origin-server",
]);

/** Like the Caddyfile of the VM: the API refuses more than 64 KB itself. */
export const maxRequestBodyBytes = 1024 * 1024;

/** A cold API on a free plan can take about a minute to wake up. */
export const upstreamTimeoutMs = 60_000;

const methodsWithoutBody = new Set(["GET", "HEAD"]);

function problem(status: number, title: string, detail: string): Response {
  return new Response(JSON.stringify({ type: "about:blank", title, status, detail }), {
    status,
    headers: {
      "content-type": "application/problem+json",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
    },
  });
}

export type ForwardOptions = {
  /** For the tests. */
  fetch?: typeof fetch;
  timeoutMs?: number;
};

/**
 * Sends the request to the same path and query on `upstream` and returns the API's answer.
 * Answers 404 for anything outside /api/, 413 for a body over 1 MB, 504 when the API does not
 * answer in time and 502 when it cannot be reached.
 */
export async function forwardToApi(
  request: Request,
  upstream: string,
  options: ForwardOptions = {},
): Promise<Response> {
  const incoming = new URL(request.url);
  // Only the path and the query come from the request; the scheme, host and port never do.
  const target = new URL(upstream);
  target.pathname = incoming.pathname;
  target.search = incoming.search;
  if (target.origin !== upstream || !target.pathname.startsWith("/api/")) {
    return problem(404, "Not Found", "There is nothing at this address.");
  }

  const headers = new Headers();
  for (const name of forwardedRequestHeaders) {
    const value = request.headers.get(name);
    if (value !== null) headers.set(name, value);
  }

  let body: ArrayBuffer | undefined;
  if (!methodsWithoutBody.has(request.method)) {
    const declared = Number(request.headers.get("content-length") ?? "0");
    if (declared > maxRequestBodyBytes) {
      return problem(413, "Content Too Large", "The request is too large.");
    }
    const bytes = await request.arrayBuffer();
    if (bytes.byteLength > maxRequestBodyBytes) {
      return problem(413, "Content Too Large", "The request is too large.");
    }
    body = bytes.byteLength > 0 ? bytes : undefined;
  }

  let answer: Response;
  try {
    answer = await (options.fetch ?? fetch)(target, {
      method: request.method,
      headers,
      body,
      // Every answer of the API is for this one request; a redirect goes back to the browser.
      cache: "no-store",
      redirect: "manual",
      signal: AbortSignal.timeout(options.timeoutMs ?? upstreamTimeoutMs),
    });
  } catch (error) {
    const timedOut = (error as { name?: unknown } | null)?.name === "TimeoutError";
    // Only the kind of failure: the address of the API is not secret, but nothing else is needed.
    console.error(`API_UPSTREAM_URL: ${timedOut ? "no answer in time" : "not reachable"}`);
    return timedOut
      ? problem(504, "Gateway Timeout", "The API did not answer in time. Try again in a minute.")
      : problem(502, "Bad Gateway", "The API could not be reached. Try again in a minute.");
  }

  const responseHeaders = new Headers();
  answer.headers.forEach((value, name) => {
    if (!droppedResponseHeaders.has(name)) responseHeaders.set(name, value);
  });
  // One header per cookie: joined with commas they could not be read.
  for (const cookie of answer.headers.getSetCookie()) {
    responseHeaders.append("set-cookie", cookie);
  }
  if (!responseHeaders.has("cache-control")) {
    responseHeaders.set("cache-control", "no-store");
  }

  const noBody = request.method === "HEAD" || [101, 204, 205, 304].includes(answer.status);
  return new Response(noBody ? null : answer.body, {
    status: answer.status,
    statusText: answer.statusText,
    headers: responseHeaders,
  });
}
