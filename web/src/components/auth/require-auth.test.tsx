import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { resetClientForTests } from "@/lib/api/client";
import { fakeApi, me, problem, tokens } from "@/test/fake-api";
import { AuthProvider } from "./auth-provider";
import { RequireAuth } from "./require-auth";

const router = vi.hoisted(() => ({ replace: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

beforeEach(() => {
  resetClientForTests();
  router.replace.mockReset();
  vi.stubGlobal("BroadcastChannel", undefined);
  window.history.replaceState(null, "", "/dashboard/bookings?tab=past&x=1");
});

afterEach(() => {
  vi.unstubAllGlobals();
  window.history.replaceState(null, "", "/");
});

const page = (
  <AuthProvider>
    <RequireAuth>
      <h1>My bookings</h1>
    </RequireAuth>
  </AuthProvider>
);

test("while the login is checked, a loading state is shown and nothing protected", () => {
  fakeApi({ "POST /api/v1/auth/refresh": () => new Promise<Response>(() => {}) });
  render(page);
  expect(screen.getByRole("status")).toHaveTextContent("Checking your login…");
  expect(screen.queryByRole("heading", { name: "My bookings" })).not.toBeInTheDocument();
  expect(router.replace).not.toHaveBeenCalled();
});

test("a visitor is sent to the login with this page, encoded, as next", async () => {
  fakeApi({ "POST /api/v1/auth/refresh": () => problem(401) });
  render(page);
  await waitFor(() => expect(router.replace).toHaveBeenCalledOnce());
  expect(router.replace).toHaveBeenCalledWith(
    "/login?next=/dashboard/bookings%3Ftab%3Dpast%26x%3D1",
  );
  expect(screen.queryByRole("heading", { name: "My bookings" })).not.toBeInTheDocument();
});

test("a logged-in student sees the page", async () => {
  fakeApi({
    "POST /api/v1/auth/refresh": () => tokens("t"),
    "GET /api/v1/me": () => Response.json(me),
  });
  render(page);
  expect(await screen.findByRole("heading", { name: "My bookings" })).toBeInTheDocument();
  expect(router.replace).not.toHaveBeenCalled();
});

test("outside an AuthProvider it counts as signed out", async () => {
  window.history.replaceState(null, "", "/book");
  render(
    <RequireAuth>
      <h1>Book</h1>
    </RequireAuth>,
  );
  await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/login?next=/book"));
});
