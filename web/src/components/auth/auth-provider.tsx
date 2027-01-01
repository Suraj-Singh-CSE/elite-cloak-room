"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { isApiError } from "@/lib/api/api-error";
import { getMe, type Me } from "@/lib/api/auth-api";
import {
  accessTokenExpiresAt,
  clearSession,
  hasAccessToken,
  logoutAllSessions,
  logoutSession,
  refreshSession,
  setAccessTokens,
  subscribeSession,
  type AccessTokens,
} from "@/lib/api/client";

/*
 * Who is logged in, for every client component: loading → signed-out | signed-in (with the user from
 * GET /api/v1/me). The access token itself stays in lib/api/client.ts; nothing here stores it.
 *
 * - On load: one silent refresh with the refresh cookie; if it works, GET /me.
 * - ~1 minute before the access token runs out, a new one is fetched, but only while the tab is
 *   visible. A hidden tab waits and refreshes when it is shown again.
 * - Tabs tell each other about logins and logouts with a BroadcastChannel (never a token): a logout
 *   signs out every tab; a login makes the others refresh silently and load the user.
 * - Children render at once; only the parts that ask `useAuth()` wait for the state.
 */

export type AuthStatus = "loading" | "signed-out" | "signed-in";

export type AuthState =
  | { status: "loading"; user: null }
  | { status: "signed-out"; user: null }
  | { status: "signed-in"; user: Me };

export type AuthContextValue = AuthState & {
  /**
   * After a login or a finished sign-up: keeps the access token in memory, loads the user and tells
   * the other tabs. Pass the tokens from the API's answer (or just the access token, assumed to be
   * valid for 15 minutes). Resolves to the user, or null when it could not be loaded.
   */
  loginWithTokens: (tokens: AccessTokens | string) => Promise<Me | null>;
  /** Logs out this browser (POST /logout), forgets the token, signs out every tab. Never throws. */
  logout: () => Promise<void>;
  /** Logs out every device (POST /logout-all). Throws ApiError if the API refuses or is down. */
  logoutAll: () => Promise<void>;
  /** Loads the user again, after a change to the account. */
  refreshUser: () => Promise<Me | null>;
  /**
   * True once the student has logged out in this tab (D18), until the next login. RequireAuth then
   * leads to the home page instead of the login, so that logging out on a protected page does not
   * end on the login screen.
   */
  loggedOutHere: boolean;
};

const noop = async () => {};

/** Outside an AuthProvider (tests, the component sheet): a visitor who is not logged in. */
const signedOutFallback: AuthContextValue = {
  status: "signed-out",
  user: null,
  loginWithTokens: async () => null,
  logout: noop,
  logoutAll: noop,
  refreshUser: async () => null,
  loggedOutHere: false,
};

const AuthContext = createContext<AuthContextValue>(signedOutFallback);

export function useAuth(): AuthContextValue {
  return useContext(AuthContext);
}

/** The name of the BroadcastChannel between tabs. Messages carry only a type, never a token. */
export const authChannelName = "ecr-auth";
type AuthMessage = { type: "login" } | { type: "logout" };

function isAuthMessage(value: unknown): value is AuthMessage {
  return (
    typeof value === "object" &&
    value !== null &&
    ((value as AuthMessage).type === "login" || (value as AuthMessage).type === "logout")
  );
}

/** Refresh this long before the access token runs out. */
export const refreshLeadMs = 60_000;
/** After a refresh that could not reach the API, try again this much later. */
export const refreshRetryMs = 30_000;

const loadingState: AuthState = { status: "loading", user: null };
const signedOutState: AuthState = { status: "signed-out", user: null };

export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>(loadingState);
  const [expiresAt, setExpiresAt] = useState<number | undefined>(undefined);
  const [loggedOutHere, setLoggedOutHere] = useState(false);
  const channelRef = useRef<BroadcastChannel | null>(null);
  const bootedRef = useRef(false);

  const post = useCallback((message: AuthMessage) => {
    try {
      channelRef.current?.postMessage(message);
    } catch {
      // A closed channel: the other tabs catch up at their next refresh.
    }
  }, []);

  /** GET /me with the token in memory. A 401 means the login is over. */
  const loadUser = useCallback(async (): Promise<Me | null> => {
    try {
      const user = await getMe();
      setState({ status: "signed-in", user });
      return user;
    } catch (error) {
      if (!(isApiError(error) && error.status === 401)) {
        // The API is down or failed: forget the token here only; the cookie still works on reload.
        if (hasAccessToken()) clearSession();
      }
      setState(signedOutState);
      return null;
    }
  }, []);

  // The client's session events: a new token moves the refresh timer; a cleared session signs out.
  useEffect(
    () =>
      subscribeSession((event) => {
        if (event.type === "tokens") {
          setExpiresAt(event.expiresAt);
        } else {
          setExpiresAt(undefined);
          setState(signedOutState);
        }
      }),
    [],
  );

  // One silent refresh when the app loads. React's strict mode runs effects twice in development;
  // the ref keeps it to one.
  useEffect(() => {
    if (bootedRef.current) return;
    bootedRef.current = true;
    void (async () => {
      if (hasAccessToken()) {
        setExpiresAt(accessTokenExpiresAt());
        await loadUser();
        return;
      }
      const outcome = await refreshSession();
      if (outcome === "refreshed") await loadUser();
      else setState(signedOutState);
    })();
  }, [loadUser]);

  // Other tabs.
  useEffect(() => {
    if (typeof BroadcastChannel === "undefined") return;
    const channel = new BroadcastChannel(authChannelName);
    channelRef.current = channel;
    channel.onmessage = (event: MessageEvent<unknown>) => {
      if (!isAuthMessage(event.data)) return;
      if (event.data.type === "logout") {
        // The other tab has already ended the login on the API.
        if (hasAccessToken()) clearSession();
        setState(signedOutState);
      } else {
        // The cookie now belongs to the new login: get our own access token with it.
        void refreshSession().then((outcome) => {
          if (outcome === "refreshed") void loadUser();
        });
      }
    };
    return () => {
      channel.close();
      channelRef.current = null;
    };
  }, [loadUser]);

  // A new access token ~1 minute before this one runs out, only while the tab is visible.
  const signedIn = state.status === "signed-in";
  useEffect(() => {
    if (!signedIn || expiresAt === undefined) return;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let cancelled = false;

    const dueAt = expiresAt - refreshLeadMs;
    const schedule = (delay: number) => {
      clearTimeout(timer);
      timer = setTimeout(check, Math.max(0, delay));
    };
    function check() {
      if (cancelled) return;
      if (Date.now() < dueAt) {
        schedule(dueAt - Date.now());
        return;
      }
      // Hidden: do nothing until the tab is shown again (no timers while hidden).
      if (document.visibilityState !== "visible") return;
      void refreshSession().then((outcome) => {
        // "refreshed" moves expiresAt and restarts this effect; "signed-out" ends it.
        if (!cancelled && outcome === "failed") schedule(refreshRetryMs);
      });
    }
    const onVisibilityChange = () => {
      if (document.visibilityState === "visible") check();
    };

    schedule(dueAt - Date.now());
    document.addEventListener("visibilitychange", onVisibilityChange);
    return () => {
      cancelled = true;
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", onVisibilityChange);
    };
  }, [signedIn, expiresAt]);

  const loginWithTokens = useCallback(
    async (tokens: AccessTokens | string) => {
      setAccessTokens(
        typeof tokens === "string" ? { accessToken: tokens, expiresIn: 900 } : tokens,
      );
      setLoggedOutHere(false);
      const user = await loadUser();
      if (user) post({ type: "login" });
      return user;
    },
    [loadUser, post],
  );

  const logout = useCallback(async () => {
    // Set first, in the same render as "signed-out", so RequireAuth never sees one without the other.
    setLoggedOutHere(true);
    try {
      await logoutSession();
    } catch {
      // The API could not be reached. The token is forgotten anyway; the cookie may keep the login
      // until it runs out or the next logout.
    }
    setState(signedOutState);
    post({ type: "logout" });
  }, [post]);

  const logoutAll = useCallback(async () => {
    setLoggedOutHere(true);
    try {
      await logoutAllSessions();
    } catch (error) {
      setLoggedOutHere(false);
      throw error;
    }
    setState(signedOutState);
    post({ type: "logout" });
  }, [post]);

  const refreshUser = useCallback(() => loadUser(), [loadUser]);

  const value = useMemo<AuthContextValue>(
    () => ({ ...state, loginWithTokens, logout, logoutAll, refreshUser, loggedOutHere }),
    [state, loginWithTokens, logout, logoutAll, refreshUser, loggedOutHere],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

/*
 * What "Logout" in the navbar does. By default it logs out at once; SiteShell wraps the page in
 * LogoutFlow (components/auth/logout-flow.tsx), whose LogoutRequestProvider opens the D18 "Log out?"
 * popup and calls `logout()` or `logoutAll()` when the student confirms.
 */
const LogoutRequestContext = createContext<(() => void | Promise<void>) | null>(null);

export function LogoutRequestProvider({
  onLogoutRequest,
  children,
}: {
  onLogoutRequest: () => void | Promise<void>;
  children: ReactNode;
}) {
  return (
    <LogoutRequestContext.Provider value={onLogoutRequest}>
      {children}
    </LogoutRequestContext.Provider>
  );
}

/** The handler of "Logout": the nearest LogoutRequestProvider's, or `logout()` of useAuth. */
export function useLogoutRequest(): () => void | Promise<void> {
  const requested = useContext(LogoutRequestContext);
  const { logout } = useAuth();
  return requested ?? logout;
}
