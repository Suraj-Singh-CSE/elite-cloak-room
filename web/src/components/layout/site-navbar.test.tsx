import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { AuthProvider, LogoutRequestProvider } from "@/components/auth/auth-provider";
import { ButtonLink } from "@/components/ui/button";
import { Link } from "@/components/ui/link";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, me, noContent, problem, tokens } from "@/test/fake-api";
import { formatMaskedPhone, SiteNavbar } from "./site-navbar";

vi.mock("next/navigation", () => ({ usePathname: () => "/" }));

beforeEach(() => {
  resetClientForTests();
  vi.stubGlobal("BroadcastChannel", undefined);
  HTMLDialogElement.prototype.close = vi.fn();
});

afterEach(() => vi.unstubAllGlobals());

const signedIn = () =>
  fakeApi({
    "POST /api/v1/auth/refresh": () => tokens("t"),
    "GET /api/v1/me": () => Response.json(me),
    "POST /api/v1/auth/logout": noContent,
  });

test("a visitor sees Login / Sign up, and Book Now goes to the login first", async () => {
  fakeApi({ "POST /api/v1/auth/refresh": () => problem(401) });
  render(
    <AuthProvider>
      <SiteNavbar socialLinks={null} />
      <ButtonLink href="/book">Book Now</ButtonLink>
    </AuthProvider>,
  );
  // Hidden (aria-hidden) until the refresh has answered.
  const [login] = await screen.findAllByRole("link", { name: "Login / Sign up" });
  expect(login).toHaveAttribute("href", "/login");
  expect(screen.queryByRole("button", { name: /account menu/ })).not.toBeInTheDocument();
  for (const link of screen.getAllByRole("link", { name: "Book Now" })) {
    expect(link).toHaveAttribute("href", "/login?next=/book");
  }
});

test("while the login is checked, Login / Sign up keeps its place but is hidden", () => {
  fakeApi({ "POST /api/v1/auth/refresh": () => new Promise<Response>(() => {}) });
  const { container } = render(
    <AuthProvider>
      <SiteNavbar socialLinks={null} />
    </AuthProvider>,
  );
  const wrapper = container.querySelector(".invisible");
  expect(wrapper).toHaveAttribute("aria-hidden", "true");
  expect(within(wrapper as HTMLElement).getByText("Login / Sign up")).toBeInTheDocument();
});

test("a logged-in student sees the account chip and menu (D-B6), and Book Now goes to /book", async () => {
  signedIn();
  render(
    <AuthProvider>
      <SiteNavbar socialLinks={null} />
      <ButtonLink href="/book">Book Now</ButtonLink>
      <Link href="/book?plan=basic">Choose Basic</Link>
    </AuthProvider>,
  );
  const chip = await screen.findByRole("button", { name: "Rahul, account menu" });
  expect(chip).toHaveTextContent("RS");
  expect(screen.queryByRole("link", { name: "Login / Sign up" })).not.toBeInTheDocument();
  // No bell on the public pages (D-B6).
  expect(screen.queryByRole("link", { name: /Notifications/ })).not.toBeInTheDocument();
  for (const link of screen.getAllByRole("link", { name: "Book Now" })) {
    expect(link).toHaveAttribute("href", "/book");
  }
  expect(screen.getByRole("link", { name: "Choose Basic" })).toHaveAttribute(
    "href",
    "/book?plan=basic",
  );

  await userEvent.click(chip);
  expect(screen.getAllByText("Rahul Sharma")[0]).toBeInTheDocument();
  expect(screen.getAllByText("+91 ***** ***10")[0]).toBeInTheDocument();
  for (const name of ["My Bookings", "Profile", "Help & Support"]) {
    expect(screen.getAllByRole("link", { name })[0]).toBeInTheDocument();
  }
  // Until the profile page exists (Phase 4), D17 is opened from its own page.
  expect(screen.getAllByRole("link", { name: "Change password" })[0]).toHaveAttribute(
    "href",
    "/account/password",
  );
});

test("Logout logs out and brings back Login / Sign up", async () => {
  const api = signedIn();
  render(
    <AuthProvider>
      <SiteNavbar socialLinks={null} />
    </AuthProvider>,
  );
  await userEvent.click(await screen.findByRole("button", { name: "Rahul, account menu" }));
  await userEvent.click(screen.getAllByRole("button", { name: "Logout" })[0]!);
  expect(await screen.findAllByRole("link", { name: "Login / Sign up" })).not.toHaveLength(0);
  expect(api.callsTo("POST /api/v1/auth/logout")).toHaveLength(1);
});

test("Logout asks the LogoutRequestProvider (or the prop) instead, for the D18 popup", async () => {
  const api = signedIn();
  const fromContext = vi.fn();
  const { unmount } = render(
    <AuthProvider>
      <LogoutRequestProvider onLogoutRequest={fromContext}>
        <SiteNavbar socialLinks={null} />
      </LogoutRequestProvider>
    </AuthProvider>,
  );
  await userEvent.click(await screen.findByRole("button", { name: "Rahul, account menu" }));
  await userEvent.click(screen.getAllByRole("button", { name: "Logout" })[0]!);
  expect(fromContext).toHaveBeenCalledOnce();
  expect(api.callsTo("POST /api/v1/auth/logout")).toHaveLength(0);
  unmount();

  resetClientForTests();
  signedIn();
  const fromProp = vi.fn();
  render(
    <AuthProvider>
      <SiteNavbar socialLinks={null} onLogoutRequest={fromProp} />
    </AuthProvider>,
  );
  await userEvent.click(await screen.findByRole("button", { name: "Rahul, account menu" }));
  await userEvent.click(screen.getAllByRole("button", { name: "Logout" })[0]!);
  expect(fromProp).toHaveBeenCalledOnce();
});

test.each([
  ["+91********10", "+91 ***** ***10"],
  ["+44*********89", "+44*********89"],
  ["", ""],
])("the masked phone %j is shown as %j", (masked, shown) => {
  expect(formatMaskedPhone(masked)).toBe(shown);
});
