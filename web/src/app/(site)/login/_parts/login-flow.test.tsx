import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { AuthProvider } from "@/components/auth/auth-provider";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, json, me, problem, tokens, type Handler } from "@/test/fake-api";
import { LoginFlow } from "./login-flow";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router, usePathname: () => "/login" }));

const REFRESH = "POST /api/v1/auth/refresh";
const PASSWORD = "POST /api/v1/auth/login/password";
const OTP_REQUEST = "POST /api/v1/auth/login/otp/request";
const OTP_VERIFY = "POST /api/v1/auth/login/otp/verify";
const ME = "GET /api/v1/me";

const secret = "Very-secret1";
const codeSent = () => json(202, { codeSentTo: "+91********10", resendAfter: 30, validFor: 300 });

function api(overrides: Record<string, Handler> = {}) {
  return fakeApi({
    [REFRESH]: () => problem(401),
    [PASSWORD]: () => tokens("access-1"),
    [OTP_REQUEST]: codeSent,
    [OTP_VERIFY]: () => tokens("access-2"),
    [ME]: () => json(200, me),
    ...overrides,
  });
}

function renderFlow(props: { next?: string; booking?: boolean } = {}) {
  return render(
    <AuthProvider>
      <LoginFlow booking={false} {...props} />
    </AuthProvider>,
  );
}

type User = ReturnType<typeof userEvent.setup>;

async function loginWithPassword(user: User, identifier = "rahul@example.com") {
  await user.type(screen.getByLabelText("Email or mobile number"), identifier);
  await user.type(screen.getByLabelText("Password", { selector: "input" }), secret);
  await user.click(screen.getByRole("button", { name: "Login" }));
}

async function openCodeTab(user: User) {
  await user.click(screen.getByRole("tab", { name: "OTP" }));
}

async function requestCode(user: User) {
  await openCodeTab(user);
  await user.type(screen.getByLabelText("Mobile number"), "98765 43210");
  await user.click(screen.getByRole("button", { name: "Send OTP" }));
  await screen.findByRole("heading", { name: "Enter the code" });
}

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

test("a password login keeps the token, loads the user and goes to the checked next", async () => {
  const calls = api();
  const user = userEvent.setup();
  renderFlow({ next: "/book" });
  await loginWithPassword(user);

  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/book"));
  const [login] = calls.callsTo(PASSWORD);
  expect(login?.body).toEqual({ identifier: "rahul@example.com", password: secret });
  expect(login?.credentials).toBe("include");
  // loginWithTokens: /me is asked with the new token.
  expect(calls.callsTo(ME)[0]?.authorization).toBe("Bearer access-1");
});

test("without next it goes to the home page", async () => {
  api();
  const user = userEvent.setup();
  renderFlow();
  await loginWithPassword(user, "98765 43210");
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
});

test("a wrong password gets the one message for every case, and the password is cleared", async () => {
  api({ [PASSWORD]: () => problem(401, { reason: "wrong-credentials" }) });
  const user = userEvent.setup();
  const { container } = renderFlow();
  await loginWithPassword(user);

  const password = screen.getByLabelText("Password", { selector: "input" });
  expect(
    await screen.findByText("Incorrect mobile number, email or password. Try again or reset it."),
  ).toBeInTheDocument();
  expect(password).toHaveAttribute("aria-invalid", "true");
  expect(password).toHaveValue("");
  // Nothing of the password is left in the page or the address.
  expect(container.innerHTML).not.toContain(secret);
  expect(window.location.href).not.toContain(secret);
  expect(router.replace).not.toHaveBeenCalled();
  // Never tells whether the account exists.
  expect(screen.queryByText(/no account|not found|doesn't exist/i)).not.toBeInTheDocument();
});

test("after a successful login the password is not left in the page either", async () => {
  api();
  const user = userEvent.setup();
  const { container } = renderFlow();
  await loginWithPassword(user);
  await waitFor(() => expect(router.replace).toHaveBeenCalled());
  expect(container.innerHTML).not.toContain(secret);
});

test("a paused password login counts down and offers the code tab with the number", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  api({
    [PASSWORD]: () =>
      problem(429, { reason: "password-login-paused", retryAfter: 90 }, { "Retry-After": "90" }),
  });
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  renderFlow();
  await loginWithPassword(user, "98765 43210");

  const alert = await screen.findByRole("alert");
  expect(alert).toHaveTextContent(
    "Too many wrong passwords. Log in with a code instead, or try your password again in 2 minutes.",
  );
  await user.type(screen.getByLabelText("Password", { selector: "input" }), secret);
  expect(screen.getByRole("button", { name: "Login" })).toBeDisabled();
  act(() => vi.advanceTimersByTime(60_000));
  expect(screen.getByRole("alert")).toHaveTextContent("again in 30 seconds");

  await user.click(within(alert).getByRole("button", { name: "Log in with a code" }));
  expect(screen.getByRole("tab", { name: "OTP" })).toHaveAttribute("aria-selected", "true");
  expect(screen.getByLabelText("Mobile number")).toHaveValue("9876543210");
});

test("the pause ends with its countdown", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  api({ [PASSWORD]: () => problem(429, { reason: "password-login-paused", retryAfter: 5 }) });
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  renderFlow();
  await loginWithPassword(user);
  await screen.findByRole("alert");
  await user.type(screen.getByLabelText("Password", { selector: "input" }), secret);
  act(() => vi.advanceTimersByTime(6_000));
  expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  expect(screen.getByRole("button", { name: "Login" })).toBeEnabled();
});

test.each([
  [
    "too many attempts",
    () => problem(429, { reason: "too-many-attempts", retryAfter: 600 }),
    "Too many attempts. For your security, please try again in 10 minutes.",
  ],
  [
    "no network",
    () => Promise.reject(new TypeError("Failed to fetch")),
    "We couldn't reach our server. Check your internet connection and try again.",
  ],
  ["503", () => problem(503), "This isn't available right now. Try again in a minute."],
] as const)("%s shows its message", async (_name, answer, message) => {
  api({ [PASSWORD]: answer as Handler });
  const user = userEvent.setup();
  renderFlow();
  await loginWithPassword(user);
  expect(await screen.findByRole("alert")).toHaveTextContent(message);
});

test("the login button waits for both fields", async () => {
  api();
  const user = userEvent.setup();
  renderFlow();
  const button = screen.getByRole("button", { name: "Login" });
  expect(button).toBeDisabled();
  await user.type(screen.getByLabelText("Email or mobile number"), "rahul@example.com");
  expect(button).toBeDisabled();
  await user.type(screen.getByLabelText("Password", { selector: "input" }), "x");
  expect(button).toBeEnabled();
});

test("links keep next: forgot password and create an account", () => {
  api();
  renderFlow({ next: "/book" });
  expect(screen.getByRole("link", { name: "Forgot password?" })).toHaveAttribute(
    "href",
    "/forgot-password?next=/book",
  );
  expect(screen.getByRole("link", { name: "Create an account" })).toHaveAttribute(
    "href",
    "/sign-up?next=/book",
  );
  expect(screen.queryByRole("button", { name: /Google/ })).not.toBeInTheDocument();
  expect(screen.queryByRole("checkbox", { name: /Remember me/ })).not.toBeInTheDocument();
});

test("coming from Book Now shows the banner and its line", () => {
  api();
  renderFlow({ next: "/book", booking: true });
  expect(screen.getByRole("status")).toHaveTextContent(
    "Login or sign up to continue your booking.",
  );
  expect(screen.getByText("Login to continue booking.")).toBeInTheDocument();
});

test("the tabs work with the arrow keys", async () => {
  api();
  const user = userEvent.setup();
  renderFlow();
  const passwordTab = screen.getByRole("tab", { name: "Password" });
  expect(passwordTab).toHaveAttribute("aria-selected", "true");
  passwordTab.focus();
  await user.keyboard("{ArrowRight}");
  const codeTab = screen.getByRole("tab", { name: "OTP" });
  expect(codeTab).toHaveAttribute("aria-selected", "true");
  expect(codeTab).toHaveFocus();
  expect(screen.getByRole("tabpanel")).toHaveAccessibleName("OTP");
});

test("a code login: request, the masked number, resend countdown, wrong code, then the right one", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  let tries = 0;
  const calls = api({
    [OTP_VERIFY]: () =>
      ++tries === 1 ? problem(401, { reason: "code-not-accepted" }) : tokens("a"),
  });
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  renderFlow({ next: "/pricing" });
  await requestCode(user);

  expect(calls.callsTo(OTP_REQUEST)[0]?.body).toEqual({ phone: "9876543210" });
  expect(screen.getByText("+91 ***** ***10")).toBeInTheDocument();
  expect(screen.getByRole("heading", { name: "Enter the code" })).toHaveFocus();
  expect(screen.getByText("Resend in 0:30")).toBeInTheDocument();
  act(() => vi.advanceTimersByTime(30_000));
  await user.click(screen.getByRole("button", { name: "Resend code" }));
  expect(await screen.findByText("We've sent you a new code.")).toBeInTheDocument();
  expect(calls.callsTo(OTP_REQUEST)).toHaveLength(2);
  expect(screen.getByText("Resend in 0:30")).toBeInTheDocument();

  await user.type(screen.getByLabelText("6-digit code"), "111111");
  await user.click(screen.getByRole("button", { name: "Login" }));
  expect(
    await screen.findByText("That code didn't work. Check it or request a new one."),
  ).toBeInTheDocument();
  expect(router.replace).not.toHaveBeenCalled();

  await user.clear(screen.getByLabelText("6-digit code"));
  await user.type(screen.getByLabelText("6-digit code"), "482719");
  await user.click(screen.getByRole("button", { name: "Login" }));
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/pricing"));
  expect(calls.callsTo(OTP_VERIFY)[1]?.body).toEqual({ phone: "9876543210", code: "482719" });
});

test("a number that is not valid is caught before sending", async () => {
  const calls = api();
  const user = userEvent.setup();
  renderFlow();
  await openCodeTab(user);
  await user.type(screen.getByLabelText("Mobile number"), "12345");
  await user.click(screen.getByRole("button", { name: "Send OTP" }));
  expect(screen.getByText("Enter a valid 10-digit mobile number.")).toBeInTheDocument();
  expect(calls.callsTo(OTP_REQUEST)).toHaveLength(0);
});

test("asking again too soon shows the wait and blocks Send OTP", async () => {
  api({ [OTP_REQUEST]: () => problem(429, { reason: "resend-cooldown", retryAfter: 20 }) });
  const user = userEvent.setup();
  renderFlow();
  await openCodeTab(user);
  await user.type(screen.getByLabelText("Mobile number"), "98765 43210");
  await user.click(screen.getByRole("button", { name: "Send OTP" }));
  expect(await screen.findByRole("alert")).toHaveTextContent(
    "We just sent you a code. You can ask for a new one in 20 seconds.",
  );
  expect(screen.getByRole("button", { name: "Send OTP" })).toBeDisabled();
});

test("Change goes back to the number, and the same number does not send a second code", async () => {
  const calls = api();
  const user = userEvent.setup();
  renderFlow();
  await requestCode(user);
  await user.click(screen.getByRole("button", { name: "Change number" }));
  expect(screen.getByRole("heading", { name: "Welcome back" })).toHaveFocus();
  expect(screen.getByLabelText("Mobile number")).toHaveValue("98765 43210");
  await user.click(screen.getByRole("button", { name: "Send OTP" }));
  await screen.findByRole("heading", { name: "Enter the code" });
  expect(calls.callsTo(OTP_REQUEST)).toHaveLength(1);
});

test("a logged-in visitor goes straight to next", async () => {
  api({ [REFRESH]: () => tokens("t") });
  renderFlow({ next: "/book" });
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/book"));
});

test("a logged-in visitor without next goes to the home page", async () => {
  api({ [REFRESH]: () => tokens("t") });
  renderFlow();
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
});
