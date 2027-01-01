import { render, screen, within } from "@testing-library/react";
import { beforeEach, expect, test, vi } from "vitest";
import { routes } from "@/lib/routes";
import NotFound, { metadata } from "./not-found";

vi.mock("next/navigation", () => ({
  usePathname: () => "/missing-page",
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }),
}));

beforeEach(() => {
  // jsdom does not have the methods of <dialog>, which the mobile menu uses.
  HTMLDialogElement.prototype.close = vi.fn();
});

test("the 404 page says what happened and keeps the navbar and footer", () => {
  const { container } = render(<NotFound />);

  const heading = screen.getByRole("heading", { level: 1 });
  expect(heading).toHaveTextContent("Page not found. This page went home for the break.");
  expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);

  expect(screen.getByRole("navigation", { name: "Main" })).toBeInTheDocument();
  expect(container.querySelector("footer")).toBeInTheDocument();

  const illustration = container.querySelector("main svg");
  expect(illustration).toHaveAttribute("aria-hidden", "true");
});

test("the 404 page links to the home page, booking and popular pages", () => {
  render(<NotFound />);
  const main = within(screen.getByRole("main"));

  expect(main.getByRole("link", { name: "Go to homepage" })).toHaveAttribute("href", routes.home);
  // Visitors log in first, then continue to the booking.
  expect(main.getByRole("link", { name: "Book a pick-up" })).toHaveAttribute(
    "href",
    `${routes.login}?next=${routes.book}`,
  );

  const popular = within(main.getByRole("navigation", { name: "Popular:" }));
  expect(
    popular.getAllByRole("link").map((link) => [link.textContent, link.getAttribute("href")]),
  ).toEqual([
    ["Pricing", routes.pricing],
    ["How it works", routes.howItWorks],
    ["My bookings", routes.bookings],
    ["Contact & Support", routes.support],
  ]);
});

test("search engines are told not to index the 404 page", () => {
  expect(metadata.robots).toMatchObject({ index: false });
});
