import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { AuthProvider } from "@/components/auth/auth-provider";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, json, me, noContent, problem, tokens, type Handler } from "@/test/fake-api";
import { ForgotPasswordFlow } from "./forgot-password-flow";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

const REFRESH = "POST /api/v1/auth/refresh";
const REQUEST = "POST /api/v1/auth/password/forgot/request";
const VERIFY = "POST /api/v1/auth/password/forgot/verify";
const RESET = "POST /api/v1/auth/password/forgot/reset";

const newPassword = "New-secret9";

function api(overrides: Record<string, Handler> = {}) {
  return fakeApi({
    [REFRESH]: () => problem(401),
    [REQUEST]: ({ body }) =>
      json(202, {
        codeSentTo: String((body as { identifier: string }).identifier).includes("@")
          ? null
          : "+91********10",
        resendAfter: 30,
        validFor: 300,
      }),
    [VERIFY]: () => json(200, { ticket: "ticket-1", validFor: 600 }),
    [RESET]: noContent,
    ...overrides,
  });
}

function renderFlow(next?: string) {
  return render(
    <AuthProvider>
      <ForgotPasswordFlow next={next} />
    </AuthProvider>,
  );
}

type User = ReturnType<typeof userEvent.setup>;

async function toCode(user: User, identifier = "98765 43210") {
  await user.type(screen.getByLabelText("Mobile number or email"), identifier);
  await user.click(screen.getByRole("button", { name: "Send code" }));
  await screen.findByRole("heading", { name: "Enter the code" });
}

async function toReset(user: User) {
  await toCode(user);
  await user.type(screen.getByLabelText("6-digit code"), "482719");
  await user.click(screen.getByRole("button", { name: "Verify" }));
  await screen.findByRole("heading", { name: "Create a new password" });
}

async function savePassword(user: User, value = newPassword) {
  await user.type(screen.getByLabelText("New password"), value);
  await user.type(screen.getByLabelText("Confirm new password"), value);
  await user.click(screen.getByRole("button", { name: "Save password" }));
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

test("all four steps with a mobile number, and the ticket stays in memory", async () => {
  const calls = api();
  const user = userEvent.setup();
  const { container } = renderFlow("/book");

  expect(screen.getByRole("link", { name: "Back to login" })).toHaveAttribute(
    "href",
    "/login?next=/book",
  );
  await toCode(user);
  expect(calls.callsTo(REQUEST)[0]?.body).toEqual({ identifier: "9876543210" });
  // Never says that the number has an account.
  expect(
    screen.getByText("If +91 ***** ***10 belongs to an account, we've sent a 6-digit code to it."),
  ).toBeInTheDocument();

  await user.type(screen.getByLabelText("6-digit code"), "482719");
  await user.click(screen.getByRole("button", { name: "Verify" }));
  await screen.findByRole("heading", { name: "Create a new password" });
  expect(calls.callsTo(VERIFY)[0]?.body).toEqual({ identifier: "9876543210", code: "482719" });
  expect(container.innerHTML).not.toContain("ticket-1");
  expect(window.location.href).not.toContain("ticket-1");

  await savePassword(user);
  expect(await screen.findByRole("heading", { name: "Password updated" })).toHaveFocus();
  expect(calls.callsTo(RESET)[0]?.body).toEqual({ ticket: "ticket-1", newPassword });
  expect(container.innerHTML).not.toContain(newPassword);
  expect(screen.getByRole("link", { name: "Go to login" })).toHaveAttribute(
    "href",
    "/login?next=/book",
  );
});

test("an email address gets the same answer, without naming a number", async () => {
  const calls = api();
  const user = userEvent.setup();
  renderFlow();
  await toCode(user, "rahul@example.com");
  expect(calls.callsTo(REQUEST)[0]?.body).toEqual({ identifier: "rahul@example.com" });
  expect(
    screen.getByText(
      "If this email belongs to an account, we've sent a 6-digit code to its mobile number.",
    ),
  ).toBeInTheDocument();
});

test("a value that is neither a number nor an email is caught before sending", async () => {
  const calls = api();
  const user = userEvent.setup();
  renderFlow();
  await user.type(screen.getByLabelText("Mobile number or email"), "rahul@");
  await user.click(screen.getByRole("button", { name: "Send code" }));
  expect(screen.getByText("Enter a valid mobile number or email address.")).toBeInTheDocument();
  expect(calls.callsTo(REQUEST)).toHaveLength(0);
});

test("a code that is not accepted gets the shared message; resend waits for its countdown", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const calls = api({ [VERIFY]: () => problem(400, { reason: "code-not-accepted" }) });
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  renderFlow();
  await toCode(user);
  expect(screen.getByText("Resend in 0:30")).toBeInTheDocument();

  await user.type(screen.getByLabelText("6-digit code"), "111111");
  await user.click(screen.getByRole("button", { name: "Verify" }));
  expect(
    await screen.findByText("That code didn't work. Check it or request a new one."),
  ).toBeInTheDocument();

  act(() => vi.advanceTimersByTime(30_000));
  await user.click(screen.getByRole("button", { name: "Resend code" }));
  expect(
    await screen.findByText("If the account exists, we've sent a new code."),
  ).toBeInTheDocument();
  expect(calls.callsTo(REQUEST)).toHaveLength(2);
});

test("a broken rule keeps the ticket, so another password works", async () => {
  let resets = 0;
  const calls = api({
    [RESET]: () =>
      ++resets === 1
        ? problem(422, {
            reason: "password-rules",
            problems: [{ reason: "same-as-phone", rule: "NOT_PHONE", message: "x" }],
          })
        : noContent(),
  });
  const user = userEvent.setup();
  renderFlow();
  await toReset(user);
  await savePassword(user, "Other-pass1");
  expect(
    await screen.findByText("Don't use your mobile number as your password."),
  ).toBeInTheDocument();
  expect(screen.getByRole("heading", { name: "Create a new password" })).toBeInTheDocument();

  await user.clear(screen.getByLabelText("New password"));
  await user.clear(screen.getByLabelText("Confirm new password"));
  await savePassword(user);
  await screen.findByRole("heading", { name: "Password updated" });
  expect(calls.callsTo(RESET).map(({ body }) => (body as { ticket: string }).ticket)).toEqual([
    "ticket-1",
    "ticket-1",
  ]);
});

test("the checklist follows what is typed and knows the number of step 1", async () => {
  api();
  const user = userEvent.setup();
  renderFlow();
  await toReset(user);
  await user.type(screen.getByLabelText("New password"), "9876543210");
  expect(screen.getByText("Not your mobile number").parentElement).toHaveTextContent("not yet");
  await user.type(screen.getByLabelText("Confirm new password"), "9876543210");
  await user.click(screen.getByRole("button", { name: "Save password" }));
  expect(screen.getAllByText("Your password doesn't meet the rules below.")[0]).toBeInTheDocument();
});

test("an expired ticket goes back to step 1 with a message", async () => {
  api({ [RESET]: () => problem(400, { reason: "verification-expired" }) });
  const user = userEvent.setup();
  renderFlow();
  await toReset(user);
  await savePassword(user);
  expect(await screen.findByRole("heading", { name: "Forgot password?" })).toHaveFocus();
  expect(screen.getByRole("status")).toHaveTextContent(
    "Your reset has expired. Ask for a new code to try again.",
  );
  expect(screen.getByLabelText("Mobile number or email")).toHaveValue("98765 43210");
});

test("too many requests count down and block Send code", async () => {
  api({ [REQUEST]: () => problem(429, { reason: "too-many-attempts", retryAfter: 120 }) });
  const user = userEvent.setup();
  renderFlow();
  await user.type(screen.getByLabelText("Mobile number or email"), "98765 43210");
  await user.click(screen.getByRole("button", { name: "Send code" }));
  expect(await screen.findByRole("alert")).toHaveTextContent("try again in 2 minutes");
  expect(screen.getByRole("button", { name: "Send code" })).toBeDisabled();
});

test("a student who was logged in is logged out here after the reset", async () => {
  const calls = api({
    [REFRESH]: () => tokens("t"),
    "GET /api/v1/me": () => json(200, me),
    "POST /api/v1/auth/logout": noContent,
  });
  const user = userEvent.setup();
  renderFlow();
  await waitFor(() => expect(calls.callsTo("GET /api/v1/me")).toHaveLength(1));
  await toReset(user);
  await savePassword(user);
  await screen.findByRole("heading", { name: "Password updated" });
  await waitFor(() => expect(calls.callsTo("POST /api/v1/auth/logout")).toHaveLength(1));
});
