import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { AuthProvider } from "@/components/auth/auth-provider";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, json, me, problem, tokens, type Handler } from "@/test/fake-api";
import { SignUpFlow } from "./sign-up-flow";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router, usePathname: () => "/sign-up" }));

const REFRESH = "POST /api/v1/auth/refresh";
const START = "POST /api/v1/auth/sign-up/start";
const RESEND = "POST /api/v1/auth/sign-up/resend";
const VERIFY = "POST /api/v1/auth/sign-up/verify";
const COMPLETE = "POST /api/v1/auth/sign-up/complete";
const ME = "GET /api/v1/me";

const password = "Safe-pass1";
const codeSent = () => json(202, { codeSentTo: "+91********10", resendAfter: 30, validFor: 300 });

/** Answers for a sign-up that works; override one address to test a failure. */
function api(overrides: Record<string, Handler> = {}) {
  return fakeApi({
    [REFRESH]: () => problem(401),
    [START]: codeSent,
    [RESEND]: codeSent,
    [VERIFY]: () => json(200, { ticket: "ticket-1", validFor: 900 }),
    [COMPLETE]: () => tokens("new-access", 900),
    [ME]: () => json(200, me),
    ...overrides,
  });
}

function renderFlow(props: { next?: string; referralEnabled?: boolean } = {}) {
  return render(
    <AuthProvider>
      <SignUpFlow referralEnabled={false} {...props} />
    </AuthProvider>,
  );
}

type User = ReturnType<typeof userEvent.setup>;

async function fillDetails(user: User, { mobile = "98765 43210", email = "" } = {}) {
  await user.type(screen.getByLabelText("Full name"), "Rahul Sharma");
  await user.type(screen.getByLabelText("Mobile number"), mobile);
  if (email) await user.type(screen.getByLabelText("Email (optional)"), email);
  await user.click(screen.getByRole("button", { name: "Continue" }));
}

async function toVerify(user: User) {
  await fillDetails(user);
  await screen.findByRole("heading", { name: "Verify your phone" });
}

async function toPassword(user: User) {
  await toVerify(user);
  await user.type(screen.getByLabelText("6-digit code"), "482719");
  await user.click(screen.getByRole("button", { name: "Verify" }));
  await screen.findByRole("heading", { name: "Set your password" });
}

async function createAccount(user: User) {
  await user.type(screen.getByLabelText("Password"), password);
  await user.type(screen.getByLabelText("Confirm password"), password);
  await user.click(screen.getByRole("checkbox", { name: /I agree to the/ }));
  await user.click(screen.getByRole("button", { name: "Create account" }));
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

test("step 1 checks the fields before sending anything", async () => {
  const user = userEvent.setup();
  const { callsTo } = api();
  renderFlow();

  const submit = screen.getByRole("button", { name: "Continue" });
  expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Create your account");
  expect(screen.getByText("Step 1 of 3")).toBeInTheDocument();
  // Disabled until the required fields have something in them (D-B5, 9).
  expect(submit).toBeDisabled();

  await fillDetails(user, { mobile: "98765 4321", email: "rahul@example" });
  expect(screen.getByLabelText("Mobile number")).toHaveAccessibleDescription(
    "+91 Enter a valid 10-digit mobile number.",
  );
  expect(screen.getByLabelText("Email (optional)")).toHaveAccessibleDescription(
    "Enter a valid email address.",
  );
  expect(screen.getByLabelText("Mobile number")).toHaveFocus();
  expect(callsTo(START)).toHaveLength(0);
  // No Google button while the googleLogin switch is off.
  expect(screen.queryByRole("button", { name: /Google/ })).not.toBeInTheDocument();
});

test("a whole sign-up: code, ticket, password, then logged in and on to Welcome", async () => {
  const user = userEvent.setup();
  const { callsTo } = api();
  renderFlow();

  await fillDetails(user, { email: "rahul@example.com" });
  expect(callsTo(START)[0]?.body).toEqual({
    fullName: "Rahul Sharma",
    phone: "9876543210",
    email: "rahul@example.com",
  });

  expect(await screen.findByText("Step 2 of 3")).toBeInTheDocument();
  // The number as the API masked it; the full number is not on the page.
  expect(screen.getByText("+91 ***** ***10")).toBeInTheDocument();
  expect(document.body.textContent).not.toContain("43210");
  expect(screen.getByRole("link", { name: "Login" })).toHaveAttribute("href", "/login");

  await user.type(screen.getByLabelText("6-digit code"), "482719");
  await user.click(screen.getByRole("button", { name: "Verify" }));
  expect(callsTo(VERIFY)[0]?.body).toEqual({ phone: "9876543210", code: "482719" });

  expect(await screen.findByText("Step 3 of 3")).toBeInTheDocument();
  expect(screen.getByRole("heading", { level: 1 })).toHaveFocus();
  expect(screen.getByRole("checkbox", { name: /WhatsApp/ })).not.toBeChecked();
  expect(screen.getByRole("link", { name: /Terms of Use/ })).toHaveAttribute("href", "/terms");
  expect(screen.getByRole("link", { name: /Privacy Policy/ })).toHaveAttribute("href", "/privacy");
  expect(screen.queryByText(/referral code/i)).not.toBeInTheDocument();

  await createAccount(user);

  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/welcome"));
  expect(callsTo(COMPLETE)).toHaveLength(1);
  expect(callsTo(COMPLETE)[0]).toMatchObject({
    credentials: "include",
    body: {
      ticket: "ticket-1",
      phone: "9876543210",
      fullName: "Rahul Sharma",
      email: "rahul@example.com",
      password,
      acceptedTerms: true,
      whatsappUpdates: false,
    },
  });
  // loginWithTokens: the new access token is used to load the user.
  expect(callsTo(ME).at(-1)?.authorization).toBe("Bearer new-access");
  // Never redirected to the home page as an already logged-in visitor.
  expect(router.replace).toHaveBeenCalledOnce();
});

test("the password goes only to signUpComplete, and is neither in the page nor the address after", async () => {
  const user = userEvent.setup();
  const { calls } = api();
  renderFlow();
  await toPassword(user);
  await createAccount(user);
  await waitFor(() => expect(router.replace).toHaveBeenCalled());

  const withPassword = calls.filter((call) => JSON.stringify(call.body ?? "").includes(password));
  expect(withPassword.map((call) => call.path)).toEqual(["/api/v1/auth/sign-up/complete"]);
  expect(document.body.innerHTML).not.toContain(password);
  for (const input of document.querySelectorAll("input")) expect(input.value).not.toBe(password);
  expect(window.location.href).not.toMatch(/Safe|9876543210|Rahul/);
  expect(router.replace.mock.calls.flat().join(" ")).not.toMatch(/Safe|9876543210|Rahul/);
});

test("the live checklist follows the password and knows the mobile number", async () => {
  const user = userEvent.setup();
  api();
  renderFlow();
  await toPassword(user);

  const checklist = within(screen.getByRole("list"));
  const items = () => checklist.getAllByRole("listitem").map((item) => item.textContent);
  expect(items()).toEqual([
    "•At least 8 characters, not yet",
    "•One number and one symbol, not yet",
    "•Not your mobile number, not yet",
  ]);

  await user.type(screen.getByLabelText("Password"), "9876543210");
  expect(items()).toEqual([
    "✓At least 8 characters, done",
    "•One number and one symbol, not yet",
    "•Not your mobile number, not yet",
  ]);

  await user.clear(screen.getByLabelText("Password"));
  await user.type(screen.getByLabelText("Password"), password);
  expect(items()).toEqual([
    "✓At least 8 characters, done",
    "✓One number and one symbol, done",
    "✓Not your mobile number, done",
  ]);
});

test("step 3 says when the passwords don't match or break a rule", async () => {
  const user = userEvent.setup();
  const { callsTo } = api();
  renderFlow();
  await toPassword(user);

  await user.type(screen.getByLabelText("Password"), "short");
  await user.type(screen.getByLabelText("Confirm password"), "shorter");
  await user.click(screen.getByRole("checkbox", { name: /I agree to the/ }));
  await user.click(screen.getByRole("button", { name: "Create account" }));

  expect(screen.getByLabelText("Password")).toHaveAccessibleDescription(
    expect.stringContaining("Your password doesn't meet the rules below."),
  );
  expect(screen.getByLabelText("Confirm password")).toHaveAccessibleDescription(
    "Passwords don't match.",
  );
  expect(callsTo(COMPLETE)).toHaveLength(0);
});

test("the code field takes a pasted code with spaces", async () => {
  const user = userEvent.setup();
  api();
  renderFlow();
  await toVerify(user);

  const code = screen.getByLabelText("6-digit code");
  expect(code).toHaveAttribute("autocomplete", "one-time-code");
  expect(code).toHaveAttribute("inputmode", "numeric");
  await user.click(code);
  await user.paste("482 719");
  expect(code).toHaveValue("482719");
  expect(screen.getByRole("button", { name: "Verify" })).toBeEnabled();
});

test("a partial code is not sent", async () => {
  const user = userEvent.setup();
  const { callsTo } = api();
  renderFlow();
  await toVerify(user);

  await user.type(screen.getByLabelText("6-digit code"), "4827");
  await user.click(screen.getByRole("button", { name: "Verify" }));
  expect(screen.getByLabelText("6-digit code")).toHaveAccessibleDescription(
    "Enter the 6-digit code.",
  );
  expect(callsTo(VERIFY)).toHaveLength(0);
});

test("a code that is not accepted is explained and can be typed again", async () => {
  const user = userEvent.setup();
  api({ [VERIFY]: () => problem(400, { reason: "code-not-accepted" }) });
  renderFlow();
  await toVerify(user);

  await user.type(screen.getByLabelText("6-digit code"), "000000");
  await user.click(screen.getByRole("button", { name: "Verify" }));

  const code = screen.getByLabelText("6-digit code");
  expect(code).toHaveAccessibleDescription("That code didn't work. Check it or request a new one.");
  expect(code).toHaveAttribute("aria-invalid", "true");
  expect(code).toHaveFocus();
  expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Verify your phone");

  await user.type(code, "1");
  expect(code).not.toHaveAttribute("aria-invalid");
});

test("Resend waits for the countdown from resendAfter, then sends a new code", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  const { callsTo } = api();
  renderFlow();
  await toVerify(user);

  expect(screen.getByText("Resend in 0:30")).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Resend code" })).not.toBeInTheDocument();
  act(() => vi.advanceTimersByTime(10_000));
  expect(screen.getByText("Resend in 0:20")).toBeInTheDocument();
  act(() => vi.advanceTimersByTime(20_000));

  await user.click(screen.getByRole("button", { name: "Resend code" }));
  expect(callsTo(RESEND)[0]?.body).toEqual({ phone: "9876543210" });
  expect(await screen.findByText("We've sent you a new code.")).toBeInTheDocument();
  expect(screen.getByText("Resend in 0:30")).toBeInTheDocument();
});

test("a 429 of Resend moves its countdown but still lets the code be sent", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  api({ [RESEND]: () => problem(429, { reason: "too-many-attempts", retryAfter: 600 }) });
  renderFlow();
  await toVerify(user);
  act(() => vi.advanceTimersByTime(30_000));

  await user.click(screen.getByRole("button", { name: "Resend code" }));
  expect(await screen.findByRole("alert")).toHaveTextContent("try again in 10 minutes.");
  expect(screen.getByText("Resend in 10:00")).toBeInTheDocument();
  await user.type(screen.getByLabelText("6-digit code"), "482719");
  expect(screen.getByRole("button", { name: "Verify" })).toBeEnabled();
});

test("Change goes back to step 1 with what was typed, and the same number needs no new code", async () => {
  const user = userEvent.setup();
  const { callsTo } = api();
  renderFlow();
  await toVerify(user);

  await user.click(screen.getByRole("button", { name: "Change number" }));
  expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Create your account");
  expect(screen.getByLabelText("Mobile number")).toHaveValue("98765 43210");

  await user.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByRole("heading", { name: "Verify your phone" });
  expect(callsTo(START)).toHaveLength(1);

  await user.click(screen.getByRole("button", { name: "Back" }));
  await user.clear(screen.getByLabelText("Mobile number"));
  await user.type(screen.getByLabelText("Mobile number"), "9123456789");
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByRole("heading", { name: "Verify your phone" });
  expect(callsTo(START)).toHaveLength(2);
  expect(callsTo(START)[1]?.body).toMatchObject({ phone: "9123456789" });
});

test("a 429 counts down from retryAfter with the button disabled", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  api({ [START]: () => problem(429, { reason: "too-many-attempts", retryAfter: 42 }) });
  renderFlow();
  await fillDetails(user);

  const alert = await screen.findByRole("alert");
  expect(alert).toHaveTextContent(
    "Too many attempts. For your security, please try again in 42 seconds.",
  );
  expect(screen.getByRole("button", { name: "Continue" })).toBeDisabled();

  act(() => vi.advanceTimersByTime(2_000));
  expect(screen.getByRole("alert")).toHaveTextContent("try again in 40 seconds.");

  act(() => vi.advanceTimersByTime(40_000));
  expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  expect(screen.getByRole("button", { name: "Continue" })).toBeEnabled();
});

test("without a network, the banner says so and Try again sends once more", async () => {
  const user = userEvent.setup();
  let failures = 1;
  const { callsTo } = api({
    [START]: () => {
      if (failures-- > 0) throw new TypeError("Failed to fetch");
      return codeSent();
    },
  });
  renderFlow();
  await fillDetails(user);

  expect(await screen.findByRole("alert")).toHaveTextContent(
    "We couldn't reach our server. Check your internet connection and try again.",
  );
  await user.click(screen.getByRole("button", { name: "Try again" }));
  expect(await screen.findByRole("heading", { name: "Verify your phone" })).toBeInTheDocument();
  expect(callsTo(START)).toHaveLength(2);
});

test("while a call runs, the button shows a spinner and a second click sends nothing", async () => {
  const user = userEvent.setup();
  let release!: () => void;
  const { callsTo } = api({
    [START]: () =>
      new Promise<Response>((resolve) => {
        release = () => resolve(codeSent());
      }),
  });
  renderFlow();
  await fillDetails(user);

  const button = screen.getByRole("button", { name: /Sending code/ });
  expect(button).toBeDisabled();
  expect(button).toHaveAttribute("aria-busy", "true");
  await user.click(button);
  expect(callsTo(START)).toHaveLength(1);
  act(() => release());
  expect(await screen.findByRole("heading", { name: "Verify your phone" })).toBeInTheDocument();
});

test("an expired phone check goes back to step 1 and explains why", async () => {
  const user = userEvent.setup();
  api({ [COMPLETE]: () => problem(400, { reason: "verification-expired" }) });
  renderFlow();
  await toPassword(user);
  await createAccount(user);

  expect(await screen.findByRole("heading", { name: "Create your account" })).toBeInTheDocument();
  expect(screen.getByRole("status")).toHaveTextContent(
    "Your phone check has expired. Verify your number again.",
  );
  expect(screen.getByLabelText("Full name")).toHaveValue("Rahul Sharma");
  expect(router.replace).not.toHaveBeenCalled();
});

test("a number that can't be used offers the login, keeping next", async () => {
  const user = userEvent.setup();
  api({ [COMPLETE]: () => problem(409, { reason: "phone-not-available" }) });
  renderFlow({ next: "/book" });
  await toPassword(user);
  await createAccount(user);

  const alert = await screen.findByRole("alert");
  expect(alert).toHaveTextContent("This number can't be used to sign up. Try logging in.");
  expect(within(alert).getByRole("link", { name: "Login" })).toHaveAttribute(
    "href",
    "/login?next=/book",
  );
  expect(router.replace).not.toHaveBeenCalled();
});

test("an email address in use sends the student back to change it; the ticket still works", async () => {
  const user = userEvent.setup();
  let emailTaken = true;
  const { callsTo } = api({
    [COMPLETE]: () => {
      if (emailTaken) {
        emailTaken = false;
        return problem(409, { reason: "email-not-available" });
      }
      return tokens("new-access");
    },
  });
  renderFlow();
  await fillDetails(user, { email: "taken@example.com" });
  await user.type(await screen.findByLabelText("6-digit code"), "482719");
  await user.click(screen.getByRole("button", { name: "Verify" }));
  await screen.findByRole("heading", { name: "Set your password" });
  await createAccount(user);

  const email = await screen.findByLabelText("Email (optional)");
  expect(email).toHaveAccessibleDescription(
    "This email address is already in use. Use another one.",
  );
  await user.clear(email);
  await user.click(screen.getByRole("button", { name: "Continue" }));
  await screen.findByRole("heading", { name: "Set your password" });
  expect(callsTo(START)).toHaveLength(1);
  expect(callsTo(VERIFY)).toHaveLength(1);

  await createAccount(user);
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/welcome"));
  expect(callsTo(COMPLETE)[1]?.body).toMatchObject({ ticket: "ticket-1" });
  expect(callsTo(COMPLETE)[1]?.body).not.toHaveProperty("email");
});

test("next is carried to Welcome", async () => {
  const user = userEvent.setup();
  api();
  renderFlow({ next: "/book?plan=basic" });
  expect(screen.getByRole("link", { name: "Login" })).toHaveAttribute(
    "href",
    "/login?next=/book%3Fplan%3Dbasic",
  );
  await toPassword(user);
  await createAccount(user);
  await waitFor(() =>
    expect(router.replace).toHaveBeenCalledWith("/welcome?next=/book%3Fplan%3Dbasic"),
  );
});

test("a logged-in student is sent on at once", async () => {
  fakeApi({ [REFRESH]: () => tokens("old"), [ME]: () => json(200, me) });
  renderFlow({ next: "/book" });
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/book"));
});

test("a logged-in student without next goes to the home page", async () => {
  fakeApi({ [REFRESH]: () => tokens("old"), [ME]: () => json(200, me) });
  renderFlow();
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
});

test("the referral code shows only when the referral switch is on", async () => {
  const user = userEvent.setup();
  api();
  renderFlow({ referralEnabled: true });
  await toPassword(user);
  await user.click(screen.getByRole("button", { name: "+ Have a referral code?" }));
  expect(screen.getByLabelText("Referral code (optional)")).toBeInTheDocument();
});
