import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  deferred,
  fakeApi,
  me,
  noContent,
  problem,
  tokens,
  type RecordedCall,
} from "@/test/fake-api";
import { ApiError } from "./api-error";
import {
  changePassword,
  forgotPasswordReset,
  forgotPasswordVerify,
  getMe,
  loginWithOtp,
  loginWithPassword,
  signUpComplete,
  signUpStart,
  signUpVerify,
} from "./auth-api";
import {
  accessTokenExpiresAt,
  authorizedRequest,
  hasAccessToken,
  logoutAllSessions,
  logoutSession,
  publicRequest,
  refreshSession,
  resetClientForTests,
  setAccessTokens,
  subscribeSession,
} from "./client";

const REFRESH = "POST /api/v1/auth/refresh";
const ME = "GET /api/v1/me";

beforeEach(() => {
  resetClientForTests();
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  vi.useRealTimers();
});

test("the access token is never written to localStorage, sessionStorage or a cookie", async () => {
  const setItem = vi.spyOn(Storage.prototype, "setItem");
  const cookieSetter = vi.fn();
  const descriptor = Object.getOwnPropertyDescriptor(Document.prototype, "cookie")!;
  Object.defineProperty(document, "cookie", {
    configurable: true,
    get: () => "",
    set: cookieSetter,
  });
  try {
    fakeApi({
      "POST /api/v1/auth/login/password": () => tokens("login-token"),
      [REFRESH]: () => tokens("refreshed-token"),
      [ME]: (call) =>
        call.authorization === "Bearer refreshed-token" ? Response.json(me) : problem(401),
    });

    const answer = await loginWithPassword({ identifier: "98765 43210", password: "pass-1234!" });
    setAccessTokens(answer);
    expect(await refreshSession()).toBe("refreshed");
    await getMe();

    expect(setItem).not.toHaveBeenCalled();
    expect(cookieSetter).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
    expect(JSON.stringify({ ...localStorage, ...sessionStorage })).not.toContain("token");
  } finally {
    delete (document as { cookie?: string }).cookie;
    Object.defineProperty(Document.prototype, "cookie", descriptor);
  }
});

test("protected calls send the bearer token and no cookies", async () => {
  const api = fakeApi({ [ME]: () => Response.json(me) });
  setAccessTokens({ accessToken: "abc", expiresIn: 900 });

  await expect(getMe()).resolves.toEqual(me);
  expect(api.calls).toEqual([
    expect.objectContaining({
      path: "/api/v1/me",
      authorization: "Bearer abc",
      credentials: "omit",
    }),
  ]);
});

test("only the calls that use the refresh cookie send credentials", async () => {
  const api = fakeApi({
    "POST /api/v1/auth/sign-up/start": () => Response.json({}, { status: 202 }),
    "POST /api/v1/auth/sign-up/verify": () => Response.json({ ticket: "t", validFor: 900 }),
    "POST /api/v1/auth/sign-up/complete": () => tokens("new", 900),
    "POST /api/v1/auth/login/otp/verify": () => tokens("otp", 900),
    "POST /api/v1/auth/password/forgot/verify": () => Response.json({ ticket: "t", validFor: 600 }),
    "POST /api/v1/auth/password/forgot/reset": noContent,
    [REFRESH]: () => tokens("r"),
    "POST /api/v1/auth/logout": noContent,
  });

  await signUpStart({ fullName: "Rahul Sharma", phone: "9876543210" });
  await signUpVerify({ phone: "9876543210", code: "123456" });
  await signUpComplete({
    ticket: "t",
    phone: "9876543210",
    fullName: "Rahul Sharma",
    password: "pass-1234!",
    acceptedTerms: true,
  });
  await loginWithOtp({ phone: "9876543210", code: "123456" });
  await forgotPasswordVerify({ identifier: "9876543210", code: "123456" });
  await forgotPasswordReset({ ticket: "t", newPassword: "pass-5678!" });
  await refreshSession();
  await logoutSession();

  const byPath = Object.fromEntries(api.calls.map((call) => [call.path, call]));
  expect(byPath["/api/v1/auth/sign-up/start"]!.credentials).toBe("omit");
  expect(byPath["/api/v1/auth/sign-up/verify"]!.credentials).toBe("omit");
  expect(byPath["/api/v1/auth/password/forgot/verify"]!.credentials).toBe("omit");
  expect(byPath["/api/v1/auth/password/forgot/reset"]!.credentials).toBe("omit");
  expect(byPath["/api/v1/auth/sign-up/complete"]!.credentials).toBe("include");
  expect(byPath["/api/v1/auth/login/otp/verify"]!.credentials).toBe("include");
  expect(byPath["/api/v1/auth/refresh"]!.credentials).toBe("include");
  expect(byPath["/api/v1/auth/logout"]!.credentials).toBe("include");
  // Public calls never carry the access token, even when one is in memory.
  for (const call of api.calls) {
    if (call.path !== "/api/v1/me") expect(call.authorization, call.path).toBeNull();
  }
});

test("parallel 401s share one refresh, then each request is retried once", async () => {
  const refreshAnswer = deferred<Response>();
  const api = fakeApi({
    [REFRESH]: () => refreshAnswer.promise,
    [ME]: (call) => (call.authorization === "Bearer new" ? Response.json(me) : problem(401)),
  });
  setAccessTokens({ accessToken: "old", expiresIn: 900 });

  const requests = Array.from({ length: 5 }, () => getMe());
  await vi.waitFor(() => expect(api.callsTo(REFRESH)).toHaveLength(1));
  refreshAnswer.resolve(tokens("new"));

  await expect(Promise.all(requests)).resolves.toEqual(Array(5).fill(me));
  expect(api.callsTo(REFRESH)).toHaveLength(1);
  const meCalls = api.callsTo(ME);
  expect(meCalls.filter((call) => call.authorization === "Bearer old")).toHaveLength(5);
  expect(meCalls.filter((call) => call.authorization === "Bearer new")).toHaveLength(5);
});

test("a request is retried only once, and a refused fresh token signs out", async () => {
  const api = fakeApi({ [REFRESH]: () => tokens("new"), [ME]: () => problem(401) });
  const events: string[] = [];
  subscribeSession((event) => events.push(event.type));
  setAccessTokens({ accessToken: "old", expiresIn: 900 });

  await expect(getMe()).rejects.toMatchObject({ status: 401 });
  expect(api.callsTo(ME)).toHaveLength(2);
  expect(api.callsTo(REFRESH)).toHaveLength(1);
  expect(hasAccessToken()).toBe(false);
  expect(events.at(-1)).toBe("signed-out");
});

test("a failed refresh signs out and does not retry the request", async () => {
  const api = fakeApi({ [REFRESH]: () => problem(401), [ME]: () => problem(401) });
  const events: string[] = [];
  subscribeSession((event) => events.push(event.type));
  setAccessTokens({ accessToken: "old", expiresIn: 900 });

  await expect(getMe()).rejects.toMatchObject({ status: 401 });
  expect(api.callsTo(ME)).toHaveLength(1);
  expect(hasAccessToken()).toBe(false);
  expect(events).toEqual(["tokens", "signed-out"]);
});

test("without a token, a protected call refreshes first", async () => {
  const api = fakeApi({ [REFRESH]: () => tokens("fresh"), [ME]: () => Response.json(me) });
  await getMe();
  expect(api.calls.map((call) => `${call.method} ${call.path}`)).toEqual([REFRESH, ME]);
  expect(api.callsTo(ME)[0]!.authorization).toBe("Bearer fresh");
});

test("an API that cannot be reached during a refresh keeps the session", async () => {
  fakeApi({
    [REFRESH]: () => Promise.reject(new TypeError("Failed to fetch")),
    [ME]: () => problem(401),
  });
  setAccessTokens({ accessToken: "old", expiresIn: 900 });
  await expect(getMe()).rejects.toBeInstanceOf(ApiError);
  expect(hasAccessToken()).toBe(true);
  expect(await refreshSession()).toBe("failed");
});

test.each([
  [
    "password login",
    () => loginWithPassword({ identifier: "a@b.in", password: "x" }),
    "POST /api/v1/auth/login/password",
    "wrong-credentials",
  ],
  [
    "OTP login",
    () => loginWithOtp({ phone: "9876543210", code: "000000" }),
    "POST /api/v1/auth/login/otp/verify",
    "code-not-accepted",
  ],
  [
    "sign-up",
    () =>
      signUpComplete({
        ticket: "t",
        phone: "9876543210",
        fullName: "A B",
        password: "x",
        acceptedTerms: true,
      }),
    "POST /api/v1/auth/sign-up/complete",
    undefined,
  ],
  [
    "forgot password",
    () => forgotPasswordVerify({ identifier: "9876543210", code: "000000" }),
    "POST /api/v1/auth/password/forgot/verify",
    undefined,
  ],
])("a 401 from %s is an answer: no refresh, no retry", async (_name, call, key, reason) => {
  const api = fakeApi({
    [key]: () => problem(401, reason ? { reason } : {}),
    [REFRESH]: () => tokens("never"),
  });
  setAccessTokens({ accessToken: "abc", expiresIn: 900 });

  await expect(call()).rejects.toMatchObject({ status: 401, reason });
  expect(api.callsTo(key)).toHaveLength(1);
  expect(api.callsTo(REFRESH)).toHaveLength(0);
  expect(hasAccessToken()).toBe(true);
});

test("a protected 401 with a reason is not refreshed; login-ended signs out", async () => {
  const api = fakeApi({
    "POST /api/v1/account/password": () => problem(401, { reason: "login-ended" }),
    [REFRESH]: () => tokens("never"),
  });
  setAccessTokens({ accessToken: "abc", expiresIn: 900 });

  await expect(changePassword({ currentPassword: "a", newPassword: "b" })).rejects.toMatchObject({
    status: 401,
    reason: "login-ended",
  });
  expect(api.callsTo(REFRESH)).toHaveLength(0);
  expect(hasAccessToken()).toBe(false);
});

test("the public login addresses cannot be called with the access token", async () => {
  await expect(authorizedRequest("/api/v1/auth/login/password")).rejects.toThrow(TypeError);
  await expect(publicRequest("https://evil.example/api/v1/me")).rejects.toThrow(TypeError);
  await expect(publicRequest("/api/v1//evil")).rejects.toThrow(TypeError);
});

test("a login during a refresh wins over the refresh's answer", async () => {
  const refreshAnswer = deferred<Response>();
  fakeApi({ [REFRESH]: () => refreshAnswer.promise });
  const running = refreshSession();
  setAccessTokens({ accessToken: "from-login", expiresIn: 900 });
  refreshAnswer.resolve(new Response(null, { status: 401 }));

  expect(await running).toBe("refreshed");
  expect(hasAccessToken()).toBe(true);
});

test("the refresh takes the cross-tab Web Lock when the browser has one", async () => {
  const request = vi.fn((_name: string, work: () => Promise<unknown>) => work());
  vi.stubGlobal("navigator", { ...navigator, locks: { request } });
  fakeApi({ [REFRESH]: () => tokens("new") });

  expect(await refreshSession()).toBe("refreshed");
  expect(request).toHaveBeenCalledWith("ecr-auth-refresh", expect.any(Function));
});

test("the access token's lifetime comes from expiresIn, never more than 15 minutes", () => {
  vi.useFakeTimers({ now: new Date("2027-01-01T10:00:00Z") });
  setAccessTokens({ accessToken: "a", expiresIn: 900 });
  expect(accessTokenExpiresAt()).toBe(Date.parse("2027-01-01T10:15:00Z"));
  setAccessTokens({ accessToken: "a", expiresIn: 86_400 });
  expect(accessTokenExpiresAt()).toBe(Date.parse("2027-01-01T10:15:00Z"));
  setAccessTokens({ accessToken: "a", expiresIn: 300 });
  expect(accessTokenExpiresAt()).toBe(Date.parse("2027-01-01T10:05:00Z"));
});

test("logout ends the login on the API and forgets the token, even when the API is down", async () => {
  const api = fakeApi({ "POST /api/v1/auth/logout": noContent });
  setAccessTokens({ accessToken: "abc", expiresIn: 900 });
  await logoutSession();
  expect(api.callsTo("POST /api/v1/auth/logout")).toHaveLength(1);
  expect(api.callsTo("POST /api/v1/auth/logout")[0]!.authorization).toBeNull();
  expect(hasAccessToken()).toBe(false);

  fakeApi({ "POST /api/v1/auth/logout": () => Promise.reject(new TypeError("offline")) });
  setAccessTokens({ accessToken: "abc", expiresIn: 900 });
  await expect(logoutSession()).rejects.toMatchObject({ status: 0 });
  expect(hasAccessToken()).toBe(false);
});

test("logout on all devices sends the token and the cookie, then forgets the token", async () => {
  const seen: RecordedCall[] = [];
  fakeApi({
    "POST /api/v1/auth/logout-all": (call) => {
      seen.push(call);
      return noContent();
    },
  });
  setAccessTokens({ accessToken: "abc", expiresIn: 900 });
  await logoutAllSessions();
  expect(seen[0]).toMatchObject({ authorization: "Bearer abc", credentials: "include" });
  expect(hasAccessToken()).toBe(false);
});

test("a 429 carries Retry-After in seconds and the reason", async () => {
  fakeApi({
    "POST /api/v1/auth/login/password": () =>
      problem(429, { reason: "password-login-paused", retryAfter: 900 }, { "Retry-After": "899" }),
  });
  const error = await loginWithPassword({ identifier: "a@b.in", password: "x" }).catch(
    (caught: unknown) => caught,
  );
  expect(error).toBeInstanceOf(ApiError);
  expect(error).toMatchObject({ status: 429, reason: "password-login-paused", retryAfter: 899 });
});
