import { routes } from "./routes";

/*
 * The page to go to after login: `/login?next=/book` continues a booking. `next` comes from the
 * address bar, so anyone can put anything there; only a path on this site is accepted, never
 * another website (open redirect).
 */

/**
 * Where to go when `next` is missing or refused: the home page for now.
 * TODO(Phase 4): routes.dashboard, once the student dashboard exists.
 */
export const defaultNextPath: string = routes.home;

/** Longer values are refused: no page on this site needs more, and long values hide tricks. */
export const maxNextPathLength = 512;

/** Pages that would send a logged-in person straight back to a login screen. */
const loginPages = [routes.login, routes.signUp, routes.forgotPassword];

const probeOrigin = "https://next-path.invalid";

function looksUnsafe(text: string): boolean {
  return (
    // Printable ASCII only: no spaces, tabs, new lines or other control characters (the URL parser
    // drops some of them, so "/\t/evil.com" would become "//evil.com"), and no look-alike letters.
    !/^[\x21-\x7e]+$/.test(text) ||
    // A single "/" at the start: "//evil.com" and "/\evil.com" are other websites to a browser.
    !text.startsWith("/") ||
    text.startsWith("//") ||
    text.includes("\\")
  );
}

/** After decoding, spaces and other letters are fine; "//", backslashes and control characters not. */
function decodedUnsafe(text: string): boolean {
  return /[\x00-\x1f\x7f\\]/.test(text) || !text.startsWith("/") || text.startsWith("//");
}

/**
 * `value` if it is a path on this site ("/book", "/dashboard/bookings?tab=past"), otherwise
 * `fallback`. Refuses: anything not starting with exactly one "/", backslashes, schemes, spaces and
 * control characters, non-ASCII, values longer than 512 characters, and the same tricks hidden with
 * percent-encoding ("/%2F%2Fevil.com", "/%5Cevil.com", up to three layers deep). Login pages give the
 * fallback too, so a login never ends on a login page.
 */
export function safeNextPath(value: unknown, fallback: string = defaultNextPath): string {
  if (typeof value !== "string" || value.length === 0 || value.length > maxNextPathLength) {
    return fallback;
  }
  if (looksUnsafe(value)) return fallback;

  // Look through percent-encoding: a later step (a router, a server) may decode it. Three layers
  // are checked; a value that is still encoded after that is refused.
  let decoded = value;
  for (let layer = 0; ; layer++) {
    let next: string;
    try {
      next = decodeURIComponent(decoded);
    } catch {
      return fallback; // A broken "%" sequence.
    }
    if (next === decoded) break;
    if (layer === 3 || decodedUnsafe(next)) return fallback;
    decoded = next;
  }

  let url: URL;
  try {
    url = new URL(value, probeOrigin);
  } catch {
    return fallback;
  }
  if (url.origin !== probeOrigin) return fallback;

  const path = `${url.pathname}${url.search}${url.hash}`;
  if (looksUnsafe(path)) return fallback;
  const decodedPath = decoded.split(/[?#]/, 1)[0] ?? decoded;
  const isLoginPage = (pathname: string) =>
    loginPages.some((page) => pathname === page || pathname.startsWith(`${page}/`));
  if (isLoginPage(url.pathname) || isLoginPage(decodedPath)) return fallback;
  return path;
}

/**
 * `/login?next=…` for a page that needs a login. `next` is encoded; slashes stay readable. A refused
 * `next` gives plain `/login`, which leads to the default page after login.
 */
export function loginHref(next: string): string {
  return withNextPath(routes.login, next);
}

/**
 * `path?next=…` with `next` checked by safeNextPath and encoded like loginHref, or just `path` when
 * there is no `next` or it is refused. Use it for links between the account pages, so that a
 * booking started with "Book Now" continues after sign-up or login.
 */
export function withNextPath(path: string, next: string | undefined): string {
  const safe = next === undefined ? "" : safeNextPath(next, "");
  return safe ? `${path}?next=${encodeURIComponent(safe).replace(/%2F/gi, "/")}` : path;
}

/** The login page, keeping `next` when there is one: "Already have an account? Log in". */
export function loginLink(next?: string): string {
  return withNextPath(routes.login, next);
}

/** The sign-up page, keeping `next` when there is one: "Don't have an account? Sign up". */
export function signUpHref(next?: string): string {
  return withNextPath(routes.signUp, next);
}
