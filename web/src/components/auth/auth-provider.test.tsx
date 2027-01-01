import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { hasAccessToken, resetClientForTests, setAccessTokens } from "@/lib/api/client";
import { fakeApi, me, noContent, problem, tokens } from "@/test/fake-api";
import {
  AuthProvider,
  LogoutRequestProvider,
  authChannelName,
  useAuth,
  useLogoutRequest,
} from "./auth-provider";

const REFRESH = "POST /api/v1/auth/refresh";
const ME = "GET /api/v1/me";

/** A BroadcastChannel between "tabs" of one test. */
class FakeChannel {
  static channels: FakeChannel[] = [];
  onmessage: ((event: MessageEvent) => void) | null = null;
  posted: unknown[] = [];
  closed = false;
  constructor(readonly name: string) {
    FakeChannel.channels.push(this);
  }
  postMessage(data: unknown) {
    this.posted.push(data);
  }
  close() {
    this.closed = true;
  }
  /** A message from another tab. */
  receive(data: unknown) {
    this.onmessage?.(new MessageEvent("message", { data }));
  }
}

function setVisibility(state: "visible" | "hidden") {
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => state });
  document.dispatchEvent(new Event("visibilitychange"));
}

function Status() {
  const auth = useAuth();
  const requestLogout = useLogoutRequest();
  return (
    <div>
      <p data-testid="status">{auth.status}</p>
      <p data-testid="name">{auth.user?.fullName ?? ""}</p>
      <button
        type="button"
        onClick={() => void auth.loginWithTokens({ accessToken: "login", expiresIn: 900 })}
      >
        login
      </button>
      <button type="button" onClick={() => void requestLogout()}>
        logout
      </button>
    </div>
  );
}

const status = () => screen.getByTestId("status").textContent;

beforeEach(() => {
  resetClientForTests();
  FakeChannel.channels = [];
  vi.stubGlobal("BroadcastChannel", FakeChannel);
  setVisibility("visible");
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

test("children render at once, before the login is known", () => {
  fakeApi({ [REFRESH]: () => new Promise<Response>(() => {}) });
  render(
    <AuthProvider>
      <h1>Public page</h1>
      <Status />
    </AuthProvider>,
  );
  expect(screen.getByRole("heading", { name: "Public page" })).toBeInTheDocument();
  expect(status()).toBe("loading");
});

test("on load: one silent refresh, then /me, then signed in", async () => {
  const api = fakeApi({
    [REFRESH]: () => tokens("boot"),
    [ME]: (call) => (call.authorization === "Bearer boot" ? Response.json(me) : problem(401)),
  });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  expect(screen.getByTestId("name")).toHaveTextContent("Rahul Sharma");
  expect(api.calls.map((call) => `${call.method} ${call.path}`)).toEqual([REFRESH, ME]);
  expect(api.callsTo(REFRESH)[0]!.credentials).toBe("include");
});

test("strict mode still sends one refresh at load", async () => {
  const { StrictMode } = await import("react");
  const api = fakeApi({ [REFRESH]: () => tokens("boot"), [ME]: () => Response.json(me) });
  render(
    <StrictMode>
      <AuthProvider>
        <Status />
      </AuthProvider>
    </StrictMode>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  expect(api.callsTo(REFRESH)).toHaveLength(1);
});

test("without a refresh cookie, the visitor is signed out and /me is never called", async () => {
  const api = fakeApi({ [REFRESH]: () => problem(401) });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-out"));
  expect(api.callsTo(ME)).toHaveLength(0);
});

test("loginWithTokens loads the user and tells the other tabs, without the token", async () => {
  fakeApi({
    [REFRESH]: () => problem(401),
    [ME]: (call) => (call.authorization === "Bearer login" ? Response.json(me) : problem(401)),
  });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-out"));
  await userEvent.click(screen.getByRole("button", { name: "login" }));
  await waitFor(() => expect(status()).toBe("signed-in"));

  const channel = FakeChannel.channels.find((c) => c.name === authChannelName && !c.closed)!;
  expect(channel.posted).toEqual([{ type: "login" }]);
  expect(JSON.stringify(channel.posted)).not.toMatch(/Bearer|accessToken/);
});

test("logout ends the login, signs out and tells the other tabs", async () => {
  const api = fakeApi({
    [REFRESH]: () => tokens("boot"),
    [ME]: () => Response.json(me),
    "POST /api/v1/auth/logout": noContent,
  });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  await userEvent.click(screen.getByRole("button", { name: "logout" }));
  await waitFor(() => expect(status()).toBe("signed-out"));
  expect(api.callsTo("POST /api/v1/auth/logout")).toHaveLength(1);
  expect(hasAccessToken()).toBe(false);
  const channel = FakeChannel.channels.find((c) => !c.closed)!;
  expect(channel.posted).toContainEqual({ type: "logout" });
});

test("a LogoutRequestProvider replaces what Logout does (the D18 confirm popup)", async () => {
  const api = fakeApi({ [REFRESH]: () => tokens("boot"), [ME]: () => Response.json(me) });
  const onLogoutRequest = vi.fn();
  render(
    <AuthProvider>
      <LogoutRequestProvider onLogoutRequest={onLogoutRequest}>
        <Status />
      </LogoutRequestProvider>
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  await userEvent.click(screen.getByRole("button", { name: "logout" }));
  expect(onLogoutRequest).toHaveBeenCalledOnce();
  expect(api.callsTo("POST /api/v1/auth/logout")).toHaveLength(0);
  expect(status()).toBe("signed-in");
});

test("a logout in another tab signs this tab out, without calling the API", async () => {
  const api = fakeApi({ [REFRESH]: () => tokens("boot"), [ME]: () => Response.json(me) });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  const channel = FakeChannel.channels.find((c) => !c.closed)!;

  act(() => channel.receive({ type: "logout" }));
  expect(status()).toBe("signed-out");
  expect(hasAccessToken()).toBe(false);
  expect(api.calls).toHaveLength(2);
});

test("a login in another tab makes this tab refresh silently and load the user", async () => {
  let cookieWorks = false;
  const api = fakeApi({
    [REFRESH]: () => (cookieWorks ? tokens("shared") : problem(401)),
    [ME]: () => Response.json(me),
  });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-out"));
  cookieWorks = true;
  const channel = FakeChannel.channels.find((c) => !c.closed)!;
  act(() => channel.receive({ type: "login" }));
  await waitFor(() => expect(status()).toBe("signed-in"));
  expect(api.callsTo(REFRESH)).toHaveLength(2);
});

test("messages of another shape are ignored", async () => {
  fakeApi({ [REFRESH]: () => tokens("boot"), [ME]: () => Response.json(me) });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  const channel = FakeChannel.channels.find((c) => !c.closed)!;
  act(() => {
    channel.receive("logout");
    channel.receive({ type: "logout-all" });
    channel.receive(null);
  });
  expect(status()).toBe("signed-in");
});

test("without BroadcastChannel the provider still works", async () => {
  vi.stubGlobal("BroadcastChannel", undefined);
  fakeApi({ [REFRESH]: () => tokens("boot"), [ME]: () => Response.json(me) });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
});

test("the token is refreshed a minute before it runs out, and not while the tab is hidden", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true, now: new Date("2027-01-01T10:00:00Z") });
  let issued = 0;
  const api = fakeApi({
    [REFRESH]: () => tokens(`t${++issued}`),
    [ME]: () => Response.json(me),
  });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  expect(api.callsTo(REFRESH)).toHaveLength(1);

  // 13 minutes later: not yet.
  await act(() => vi.advanceTimersByTimeAsync(13 * 60_000));
  expect(api.callsTo(REFRESH)).toHaveLength(1);

  // At 14 minutes (one before the end): a new token.
  await act(() => vi.advanceTimersByTimeAsync(60_000));
  await waitFor(() => expect(api.callsTo(REFRESH)).toHaveLength(2));

  // Hidden tab: the next one is due at 28 minutes, but nothing happens, even much later.
  setVisibility("hidden");
  await act(() => vi.advanceTimersByTimeAsync(30 * 60_000));
  expect(api.callsTo(REFRESH)).toHaveLength(2);
  expect(vi.getTimerCount()).toBe(0);

  // Shown again: refreshes at once.
  act(() => setVisibility("visible"));
  await waitFor(() => expect(api.callsTo(REFRESH)).toHaveLength(3));
  expect(status()).toBe("signed-in");
});

test("a refused proactive refresh signs out", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true, now: new Date("2027-01-01T10:00:00Z") });
  let first = true;
  fakeApi({
    [REFRESH]: () => {
      if (first) {
        first = false;
        return tokens("boot");
      }
      return problem(401);
    },
    [ME]: () => Response.json(me),
  });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  await act(() => vi.advanceTimersByTimeAsync(14 * 60_000));
  await waitFor(() => expect(status()).toBe("signed-out"));
});

test("a session cleared by the API client (refused refresh on a call) signs out", async () => {
  fakeApi({ [REFRESH]: () => tokens("boot"), [ME]: () => Response.json(me) });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  const { clearSession } = await import("@/lib/api/client");
  act(() => clearSession());
  expect(status()).toBe("signed-out");
});

test("a token already in memory is used without a refresh", async () => {
  setAccessTokens({ accessToken: "kept", expiresIn: 900 });
  const api = fakeApi({ [ME]: () => Response.json(me) });
  render(
    <AuthProvider>
      <Status />
    </AuthProvider>,
  );
  await waitFor(() => expect(status()).toBe("signed-in"));
  expect(api.callsTo(REFRESH)).toHaveLength(0);
});
