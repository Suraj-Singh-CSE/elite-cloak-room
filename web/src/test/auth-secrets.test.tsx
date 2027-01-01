import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { ForgotPasswordFlow } from "@/app/(site)/forgot-password/_parts/forgot-password-flow";
import { LoginFlow } from "@/app/(site)/login/_parts/login-flow";
import { SignUpFlow } from "@/app/(site)/sign-up/_parts/sign-up-flow";
import { AuthProvider } from "@/components/auth/auth-provider";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, json, me, noContent, problem, tokens } from "@/test/fake-api";

/*
 * Part 2.9, the security check of the website: during every login, sign-up and "Forgot password"
 * flow, no token, password, code or ticket is written anywhere a script or another tab could read it
 * later (localStorage, sessionStorage, a cookie, the address, the history, the console, a message
 * between tabs), and no password stays in the page or the address after it was sent.
 */

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router, usePathname: () => "/login" }));

const ACCESS = "access-token-secret-1";
const PASSWORD = "Very-secret#1";
const NEW_PASSWORD = "Brand-new#22";
const CODE = "482719";
const TICKET = "ticket-secret-1";
const SECRETS = [ACCESS, PASSWORD, NEW_PASSWORD, CODE, TICKET];

type Written = { where: string; value: string };

/** Records every place a value can be written to and read again later. */
function watchWrites(): Written[] {
  const written: Written[] = [];
  const record = (where: string) => (...values: unknown[]) => {
    written.push({ where, value: values.map((value) => safeString(value)).join(" ") });
  };
  vi.spyOn(Storage.prototype, "setItem").mockImplementation(record("storage"));
  const cookie = Object.getOwnPropertyDescriptor(Document.prototype, "cookie");
  Object.defineProperty(document, "cookie", {
    configurable: true,
    get: () => cookie?.get?.call(document) ?? "",
    set: record("document.cookie"),
  });
  vi.spyOn(window.history, "pushState").mockImplementation(record("history.pushState"));
  vi.spyOn(window.history, "replaceState").mockImplementation(record("history.replaceState"));
  for (const level of ["log", "info", "warn", "error", "debug"] as const) {
    vi.spyOn(console, level).mockImplementation(record(`console.${level}`));
  }
  class RecordingChannel {
    onmessage: ((event: MessageEvent) => void) | null = null;
    constructor(readonly name: string) {}
    postMessage(message: unknown) {
      record(`BroadcastChannel(${this.name})`)(message);
    }
    addEventListener() {}
    removeEventListener() {}
    close() {}
  }
  vi.stubGlobal("BroadcastChannel", RecordingChannel);
  return written;
}

function safeString(value: unknown): string {
  if (typeof value === "string") return value;
  try {
    return JSON.stringify(value) ?? String(value);
  } catch {
    return String(value);
  }
}

/**
 * Nothing secret was written, and nothing secret is left in the page or the address. `shownInPage`
 * may stay on the screen: a used code, which the code field shows until the next page opens.
 */
function expectNoSecretLeft(written: Written[], container: HTMLElement, shownInPage: string[] = []) {
  for (const { where, value } of written) {
    for (const secret of SECRETS) {
      expect(value, `${where} got a secret`).not.toContain(secret);
    }
  }
  expect(localStorage.length).toBe(0);
  expect(sessionStorage.length).toBe(0);
  for (const secret of SECRETS) {
    expect(document.cookie).not.toContain(secret);
    expect(window.location.href).not.toContain(secret);
    if (!shownInPage.includes(secret)) expect(container.innerHTML).not.toContain(secret);
  }
}

/** No field of the page still holds a password. */
function expectNoPasswordInFields() {
  for (const input of document.querySelectorAll("input")) {
    expect(input.value).not.toBe(PASSWORD);
    expect(input.value).not.toBe(NEW_PASSWORD);
  }
}

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  localStorage.clear();
  sessionStorage.clear();
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  Reflect.deleteProperty(document, "cookie");
});

test("a password login writes no token or password anywhere, and clears the password", async () => {
  const written = watchWrites();
  let attempts = 0;
  fakeApi({
    "POST /api/v1/auth/refresh": () => problem(401),
    "POST /api/v1/auth/login/password": () =>
      ++attempts === 1 ? problem(401, { reason: "wrong-credentials" }) : tokens(ACCESS),
    "GET /api/v1/me": () => json(200, me),
  });
  const user = userEvent.setup();
  const { container } = render(
    <AuthProvider>
      <LoginFlow booking={false} next="/book" />
    </AuthProvider>,
  );
  await user.type(screen.getByLabelText("Email or mobile number"), "rahul@example.com");
  const password = screen.getByLabelText("Password", { selector: "input" });

  // A wrong password first: the field is empty again.
  await user.type(password, PASSWORD);
  await user.click(screen.getByRole("button", { name: "Login" }));
  await screen.findByText(/Incorrect mobile number, email or password/);
  expectNoPasswordInFields();
  expectNoSecretLeft(written, container);

  // Then the right one.
  await user.type(password, PASSWORD);
  await user.click(screen.getByRole("button", { name: "Login" }));
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/book"));
  expectNoPasswordInFields();
  expectNoSecretLeft(written, container);
});

test("a code login writes no token or code anywhere", async () => {
  const written = watchWrites();
  fakeApi({
    "POST /api/v1/auth/refresh": () => problem(401),
    "POST /api/v1/auth/login/otp/request": () =>
      json(202, { codeSentTo: "+91********10", resendAfter: 30, validFor: 300 }),
    "POST /api/v1/auth/login/otp/verify": () => tokens(ACCESS),
    "GET /api/v1/me": () => json(200, me),
  });
  const user = userEvent.setup();
  const { container } = render(
    <AuthProvider>
      <LoginFlow booking={false} />
    </AuthProvider>,
  );
  await user.click(screen.getByRole("tab", { name: "OTP" }));
  await user.type(screen.getByLabelText("Mobile number"), "98765 43210");
  await user.click(screen.getByRole("button", { name: "Send OTP" }));
  await user.type(await screen.findByLabelText("6-digit code"), CODE);
  await user.click(screen.getByRole("button", { name: "Login" }));
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
  expectNoSecretLeft(written, container, [CODE]);
});

test("a sign-up writes no token, ticket, code or password anywhere", async () => {
  const written = watchWrites();
  fakeApi({
    "POST /api/v1/auth/refresh": () => problem(401),
    "POST /api/v1/auth/sign-up/start": () =>
      json(202, { codeSentTo: "+91********10", resendAfter: 30, validFor: 300 }),
    "POST /api/v1/auth/sign-up/verify": () => json(200, { ticket: TICKET, validFor: 900 }),
    "POST /api/v1/auth/sign-up/complete": () => tokens(ACCESS),
    "GET /api/v1/me": () => json(200, me),
  });
  const user = userEvent.setup();
  const { container } = render(
    <AuthProvider>
      <SignUpFlow next="/book" />
    </AuthProvider>,
  );
  await user.type(screen.getByLabelText("Full name"), "Rahul Sharma");
  await user.type(screen.getByLabelText("Mobile number"), "98765 43210");
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await user.type(await screen.findByLabelText("6-digit code"), CODE);
  await user.click(screen.getByRole("button", { name: "Verify" }));
  await screen.findByRole("heading", { name: "Set your password" });
  expectNoSecretLeft(written, container);

  await user.type(screen.getByLabelText("Password"), PASSWORD);
  await user.type(screen.getByLabelText("Confirm password"), PASSWORD);
  await user.click(screen.getByRole("checkbox", { name: /I agree to the/ }));
  await user.click(screen.getByRole("button", { name: "Create account" }));
  await waitFor(() => expect(router.replace).toHaveBeenCalled());
  expect(String(router.replace.mock.calls[0]?.[0])).not.toMatch(/ticket|secret|482719/i);
  expectNoSecretLeft(written, container);
});

test("forgot password writes no ticket, code or password anywhere", async () => {
  const written = watchWrites();
  fakeApi({
    "POST /api/v1/auth/refresh": () => problem(401),
    "POST /api/v1/auth/password/forgot/request": () =>
      json(202, { codeSentTo: "+91********10", resendAfter: 30, validFor: 300 }),
    "POST /api/v1/auth/password/forgot/verify": () => json(200, { ticket: TICKET, validFor: 600 }),
    "POST /api/v1/auth/password/forgot/reset": noContent,
  });
  const user = userEvent.setup();
  const { container } = render(
    <AuthProvider>
      <ForgotPasswordFlow next="/book" />
    </AuthProvider>,
  );
  await user.type(screen.getByLabelText("Mobile number or email"), "98765 43210");
  await user.click(screen.getByRole("button", { name: "Send code" }));
  await user.type(await screen.findByLabelText("6-digit code"), CODE);
  await user.click(screen.getByRole("button", { name: "Verify" }));
  await screen.findByRole("heading", { name: "Create a new password" });
  expectNoSecretLeft(written, container);

  await user.type(screen.getByLabelText("New password"), NEW_PASSWORD);
  await user.type(screen.getByLabelText("Confirm new password"), NEW_PASSWORD);
  await user.click(screen.getByRole("button", { name: "Save password" }));
  await screen.findByRole("heading", { name: "Password updated" });
  expectNoPasswordInFields();
  expectNoSecretLeft(written, container);
});

test("the watcher itself sees every kind of write", () => {
  const written = watchWrites();
  localStorage.setItem("a", ACCESS);
  sessionStorage.setItem("b", ACCESS);
  document.cookie = `c=${ACCESS}`;
  window.history.replaceState(null, "", `/?t=${ACCESS}`);
  console.info(ACCESS);
  new BroadcastChannel("tabs").postMessage({ token: ACCESS });
  expect(written.map(({ where }) => where)).toEqual([
    "storage",
    "storage",
    "document.cookie",
    "history.replaceState",
    "console.info",
    "BroadcastChannel(tabs)",
  ]);
  expect(written.every(({ value }) => value.includes(ACCESS))).toBe(true);
});
