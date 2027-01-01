import { ApiError, apiErrorFromResponse, networkError } from "./api-error";
import { apiOrigin } from "./config";

/*
 * The one place that talks to the API, and the only place that holds the access token.
 *
 * - The access token lives only in this module's memory. It is never written to localStorage,
 *   sessionStorage, a cookie or a BroadcastChannel message; a reload loses it, and the refresh
 *   cookie (HttpOnly, path /api/v1/auth, set by the API) gets a new one.
 * - `publicRequest` is for the login, sign-up and "Forgot password" addresses. It never sends the
 *   access token and never refreshes: a 401 there is an answer (wrong password, wrong code).
 * - `authorizedRequest` sends `Authorization: Bearer`. On a 401 without a `reason` (the token ran
 *   out or was refused) it refreshes once, shared by every call that is waiting, and retries the
 *   request once. If the refresh is refused, the session is cleared (signed out).
 * - Cookies are sent (`credentials: "include"`) only to the /api/v1/auth addresses that read, set or
 *   delete the refresh cookie; every other call omits them.
 */

export type AccessTokens = {
  accessToken: string;
  /** Seconds until the access token runs out (900 = 15 minutes). */
  expiresIn: number;
};

export type RefreshOutcome =
  /** A new access token is in memory. */
  | "refreshed"
  /** The API refused the refresh cookie (none, expired, ended): the session is cleared. */
  | "signed-out"
  /** The API could not be reached or failed; the session is left as it was. */
  | "failed";

export type SessionEvent = { type: "tokens"; expiresAt: number } | { type: "signed-out" };

type Session = { accessToken: string; expiresAt: number };

export const authPaths = {
  refresh: "/api/v1/auth/refresh",
  logout: "/api/v1/auth/logout",
  logoutAll: "/api/v1/auth/logout-all",
} as const;

/** The longest lifetime the API gives an access token (ACCESS_TOKEN_LIFETIME may only shorten it). */
const maxAccessTokenSeconds = 15 * 60;
/** Every call gives up after this long, so a hanging request cannot hold the refresh lock forever. */
const requestTimeoutMs = 20_000;
/** Name of the Web Lock that lets only one tab at a time use the refresh cookie. */
const refreshLockName = "ecr-auth-refresh";

let session: Session | null = null;
/** Goes up on every login, refresh and logout, so an older refresh cannot overwrite a newer state. */
let generation = 0;
let refreshInFlight: Promise<RefreshOutcome> | null = null;
const listeners = new Set<(event: SessionEvent) => void>();

function emit(event: SessionEvent) {
  for (const listener of [...listeners]) listener(event);
}

/** Called on every new access token and when the session is cleared. Returns an unsubscribe. */
export function subscribeSession(listener: (event: SessionEvent) => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

/** Keeps a new access token in memory, from a login, a finished sign-up or a refresh. */
export function setAccessTokens({ accessToken, expiresIn }: AccessTokens): void {
  if (typeof accessToken !== "string" || accessToken.length === 0) {
    throw new TypeError("The access token is missing");
  }
  const seconds =
    typeof expiresIn === "number" && Number.isFinite(expiresIn) && expiresIn > 0
      ? Math.min(expiresIn, maxAccessTokenSeconds)
      : maxAccessTokenSeconds;
  generation += 1;
  session = { accessToken, expiresAt: Date.now() + seconds * 1000 };
  emit({ type: "tokens", expiresAt: session.expiresAt });
}

/** Forgets the access token in this tab. It does not tell the API; see `logoutSession`. */
export function clearSession(): void {
  generation += 1;
  session = null;
  emit({ type: "signed-out" });
}

export function hasAccessToken(): boolean {
  return session !== null;
}

/** When the access token in memory runs out (ms since 1970), or undefined without one. */
export function accessTokenExpiresAt(): number | undefined {
  return session?.expiresAt;
}

type RequestOptions = {
  method?: "GET" | "POST" | "PATCH" | "DELETE";
  /** Sent as JSON. */
  body?: unknown;
  /** Send and accept cookies: only for the /api/v1/auth addresses that use the refresh cookie. */
  withCookie?: boolean;
  signal?: AbortSignal;
};

function timeoutSignal(signal: AbortSignal | undefined): AbortSignal | undefined {
  if (typeof AbortSignal === "undefined" || typeof AbortSignal.timeout !== "function")
    return signal;
  const timeout = AbortSignal.timeout(requestTimeoutMs);
  if (!signal) return timeout;
  return typeof AbortSignal.any === "function" ? AbortSignal.any([signal, timeout]) : signal;
}

async function send(
  path: string,
  options: RequestOptions,
  accessToken?: string,
): Promise<Response> {
  // Only our own API paths, so a caller can never send the token to another address.
  if (!path.startsWith("/api/v1/") || path.includes("//") || path.includes("\\")) {
    throw new TypeError(`Not an API path: ${path}`);
  }
  const headers: Record<string, string> = { Accept: "application/json, application/problem+json" };
  let body: string | undefined;
  if (options.body !== undefined) {
    headers["Content-Type"] = "application/json";
    body = JSON.stringify(options.body);
  }
  if (accessToken) headers.Authorization = `Bearer ${accessToken}`;

  try {
    return await fetch(`${apiOrigin}${path}`, {
      method: options.method ?? "GET",
      headers,
      body,
      credentials: options.withCookie ? "include" : "omit",
      cache: "no-store",
      // The API never redirects; following one could send the request somewhere else.
      redirect: "error",
      signal: timeoutSignal(options.signal),
    });
  } catch (error) {
    // The caller cancelled: let it see its own AbortError.
    if (options.signal?.aborted) throw error;
    throw networkError();
  }
}

async function readBody<T>(response: Response): Promise<T> {
  if (response.status === 204 || response.status === 205) return undefined as T;
  const text = await response.text();
  if (text.length === 0) return undefined as T;
  try {
    return JSON.parse(text) as T;
  } catch {
    throw new ApiError({ status: response.status, detail: "The answer could not be read." });
  }
}

/** Whether a 401 names a `reason`: then it is an answer, not an expired token. */
async function reasonOf(response: Response): Promise<string | undefined> {
  try {
    const body: unknown = await response.clone().json();
    return typeof body === "object" && body !== null && "reason" in body
      ? String((body as { reason: unknown }).reason)
      : undefined;
  } catch {
    return undefined;
  }
}

/** Lets only one tab at a time send the refresh cookie (Web Locks), where the browser has them. */
async function withRefreshLock<T>(work: () => Promise<T>): Promise<T> {
  const locks = typeof navigator !== "undefined" ? navigator.locks : undefined;
  if (!locks || typeof locks.request !== "function") return work();
  return locks.request(refreshLockName, work) as Promise<T>;
}

function isAccessTokens(value: unknown): value is AccessTokens {
  return (
    typeof value === "object" &&
    value !== null &&
    typeof (value as AccessTokens).accessToken === "string" &&
    (value as AccessTokens).accessToken.length > 0 &&
    typeof (value as AccessTokens).expiresIn === "number"
  );
}

async function runRefresh(): Promise<RefreshOutcome> {
  const started = generation;
  let response: Response;
  try {
    response = await withRefreshLock(() =>
      send(authPaths.refresh, { method: "POST", withCookie: true }),
    );
  } catch {
    return generation === started ? "failed" : session ? "refreshed" : "signed-out";
  }
  // A login or logout happened meanwhile: that newer state wins.
  if (generation !== started) return session ? "refreshed" : "signed-out";

  if (response.ok) {
    let tokens: unknown;
    try {
      tokens = await response.json();
    } catch {
      return "failed";
    }
    if (!isAccessTokens(tokens)) return "failed";
    setAccessTokens(tokens);
    return "refreshed";
  }
  // The body of a refused refresh is not needed; let the browser close the stream.
  void response.body?.cancel().catch(() => undefined);
  if (response.status === 401) {
    clearSession();
    return "signed-out";
  }
  return "failed";
}

/**
 * Swaps the refresh cookie for a new access token. Calls made while one is running share it, so
 * parallel 401s cause exactly one refresh.
 */
export function refreshSession(): Promise<RefreshOutcome> {
  refreshInFlight ??= runRefresh().finally(() => {
    refreshInFlight = null;
  });
  return refreshInFlight;
}

/** After `usedToken` got a 401: refresh, unless another call has already replaced that token. */
function refreshAfterRejected(usedToken: string): Promise<RefreshOutcome> {
  if (session && session.accessToken !== usedToken && !refreshInFlight) {
    return Promise.resolve("refreshed");
  }
  return refreshSession();
}

const signedOutError = () => new ApiError({ status: 401, detail: "You need to log in first." });

/** A call to an address that is open to everyone. Never sends the access token, never refreshes. */
export async function publicRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const response = await send(path, options);
  if (!response.ok) throw await apiErrorFromResponse(response);
  return readBody<T>(response);
}

/**
 * A call that needs the access token. Refreshes first when there is none, and once more on a 401
 * without a reason, then retries once. Throws ApiError 401 (and clears the session) when the login
 * is over.
 */
export async function authorizedRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  return (await authorizedRequestWithStatus<T>(path, options)).body;
}

/**
 * `authorizedRequest` that also gives the status of the answer, for the few addresses whose status
 * means something, such as 200 (a draft resumed) or 201 (a new one) of `POST /api/v1/bookings`.
 */
export async function authorizedRequestWithStatus<T>(
  path: string,
  options: RequestOptions = {},
): Promise<{ status: number; body: T }> {
  if (path.startsWith("/api/v1/auth/") && path !== authPaths.logoutAll) {
    throw new TypeError(`${path} is a public address: use publicRequest`);
  }

  if (!session) {
    const outcome = await refreshSession();
    if (!session) throw outcome === "failed" ? networkError() : signedOutError();
  }
  const usedToken = session.accessToken;
  let response = await send(path, options, usedToken);

  if (response.status === 401) {
    const reason = await reasonOf(response);
    if (reason === undefined) {
      const outcome = await refreshAfterRejected(usedToken);
      if (outcome === "refreshed" && session) {
        response = await send(path, options, session.accessToken);
        // A brand-new token refused: the account cannot log in (locked, disabled, deleted).
        if (response.status === 401) clearSession();
      } else if (outcome === "signed-out") {
        throw signedOutError();
      }
    } else if (reason === "login-ended") {
      clearSession();
    }
  }

  if (!response.ok) throw await apiErrorFromResponse(response);
  return { status: response.status, body: await readBody<T>(response) };
}

/**
 * Ends the login of the refresh cookie (this browser) and forgets the access token. Waits for a
 * running refresh and takes the refresh lock, so it never races another tab's rotation. The session
 * is cleared even when the API cannot be reached.
 */
export async function logoutSession(): Promise<void> {
  if (refreshInFlight) await refreshInFlight.catch(() => undefined);
  try {
    await withRefreshLock(() =>
      publicRequest<void>(authPaths.logout, { method: "POST", withCookie: true }),
    );
  } finally {
    clearSession();
  }
}

/** Ends every login of the user, on every device, and deletes the cookie here. */
export async function logoutAllSessions(): Promise<void> {
  try {
    await authorizedRequest<void>(authPaths.logoutAll, { method: "POST", withCookie: true });
  } catch (error) {
    // Already signed out: nothing is left to end here.
    if (error instanceof ApiError && error.status === 401) {
      if (session) clearSession();
      return;
    }
    throw error;
  }
  clearSession();
}

/** Tests only: forget everything this module keeps. */
export function resetClientForTests(): void {
  session = null;
  generation = 0;
  refreshInFlight = null;
  listeners.clear();
}
