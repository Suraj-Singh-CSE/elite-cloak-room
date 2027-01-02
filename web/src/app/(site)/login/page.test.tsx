import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, expect, test, vi } from "vitest";
import { AuthProvider } from "@/components/auth/auth-provider";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, json, me, problem, tokens } from "@/test/fake-api";
import LoginPage, { metadata } from "./page";

const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  fakeApi({
    "POST /api/v1/auth/refresh": () => problem(401),
    "POST /api/v1/auth/login/password": () => tokens("a"),
    "GET /api/v1/me": () => json(200, me),
  });
});

async function renderPage(searchParams: Record<string, string | string[]>) {
  render(
    <AuthProvider>
      {await LoginPage({
        searchParams: Promise.resolve(searchParams),
        params: Promise.resolve({}),
      })}
    </AuthProvider>,
  );
}

test("the login is kept out of search results", () => {
  expect(metadata.robots).toEqual({ index: false, follow: true });
  expect(metadata.title).toBe("Login");
  expect(metadata.alternates?.canonical).toMatch(/\/login$/);
});

test("next=/book shows the booking banner and is kept on the links", async () => {
  await renderPage({ next: "/book?plan=basic" });
  expect(screen.getByText("Login or sign up to continue your booking.")).toBeInTheDocument();
  expect(screen.getByRole("link", { name: "Create an account" })).toHaveAttribute(
    "href",
    "/sign-up?next=/book%3Fplan%3Dbasic",
  );
});

test("another page as next shows no booking banner", async () => {
  await renderPage({ next: "/pricing" });
  expect(screen.queryByText(/continue your booking/)).not.toBeInTheDocument();
  expect(screen.getByText("Login to manage your bookings.")).toBeInTheDocument();
});

test.each([
  ["//evil.example"],
  ["https://evil.example/book"],
  ["/%2F%2Fevil.example/book"],
  ["/\\evil.example"],
  ["/login"],
])("the unsafe next %j is dropped", async (next) => {
  await renderPage({ next });
  expect(screen.queryByText(/continue your booking/)).not.toBeInTheDocument();
  expect(screen.getByRole("link", { name: "Create an account" })).toHaveAttribute(
    "href",
    "/sign-up",
  );
  expect(screen.getByRole("link", { name: "Forgot password?" })).toHaveAttribute(
    "href",
    "/forgot-password",
  );
});

test("the page has one h1 and the login picture with its alt text", async () => {
  await renderPage({});
  expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
  const picture = screen.getByRole("img", {
    name: "A student riding a bicycle with a parcel on the back",
  });
  expect(picture.tagName).toBe("IMG");
  expect(picture).toHaveAttribute("src", "/illustrations/account-login.webp");
  expect(picture).toHaveAttribute("width", "714");
  expect(picture).toHaveAttribute("height", "524");
});

test("after login, a malicious next leads to the home page, never to the other website", async () => {
  const user = userEvent.setup();
  await renderPage({ next: "https://evil.example/steal" });
  await user.type(screen.getByLabelText("Email or mobile number"), "rahul@example.com");
  await user.type(screen.getByLabelText("Password", { selector: "input" }), "Very-secret1");
  await user.click(screen.getByRole("button", { name: "Login" }));
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
  expect(router.replace).not.toHaveBeenCalledWith(expect.stringContaining("evil"));
});
