import type { ComponentProps } from "react";
import { render, screen } from "@testing-library/react";
import { beforeEach, expect, test, vi } from "vitest";
import NotFound from "@/app/not-found";
import { ButtonLink } from "@/components/ui/button";
import { Link } from "@/components/ui/link";
import { builtRoutes } from "@/lib/routes";
import { Footer } from "./footer";
import { MobileMenu } from "./mobile-menu";
import { Navbar } from "./navbar";

// Next.js does not show `prefetch` in the page, so the test link writes it in an attribute.
vi.mock("next/link", () => ({
  default: ({ prefetch, href, ...props }: ComponentProps<"a"> & { prefetch?: unknown }) => (
    <a {...props} href={String(href)} data-prefetch={String(prefetch)} />
  ),
}));
vi.mock("next/navigation", () => ({
  usePathname: () => "/",
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }),
}));

beforeEach(() => {
  HTMLDialogElement.prototype.close = vi.fn();
});

/** Every link on this site that is shown, with its prefetch value. */
function siteLinks() {
  return screen
    .getAllByRole("link", { hidden: true })
    .map((link) => [link.getAttribute("href")!, link.dataset.prefetch] as const)
    .filter(([href]) => href.startsWith("/"));
}

function expectPrefetchOnlyForBuiltPages() {
  const links = siteLinks();
  expect(links.length).toBeGreaterThan(0);
  for (const [href, prefetch] of links) {
    const path = href.split(/[?#]/, 1)[0]!;
    expect([href, prefetch]).toEqual([href, builtRoutes.has(path) ? "auto" : "false"]);
  }
}

test("Link and ButtonLink preload built pages only, unless told otherwise", () => {
  render(
    <>
      <Link href="/pricing">Pricing</Link>
      <Link href="/login">Login</Link>
      <ButtonLink href="/support">Support</ButtonLink>
      <ButtonLink href="/book">Book</ButtonLink>
      <Link href="/pricing" prefetch={false}>
        Pricing, not preloaded
      </Link>
    </>,
  );
  const prefetchOf = (name: string) => screen.getByRole("link", { name }).dataset.prefetch;
  expect(prefetchOf("Pricing")).toBe("auto");
  expect(prefetchOf("Support")).toBe("auto");
  expect(prefetchOf("Login")).toBe("auto");
  // A visitor's "Book" leads to /login?next=/book, and the login is built.
  expect(prefetchOf("Book")).toBe("auto");
  expect(prefetchOf("Pricing, not preloaded")).toBe("false");
});

test("the navbar for a visitor preloads built pages only", () => {
  render(<Navbar socialLinks={null} />);
  expectPrefetchOnlyForBuiltPages();
  expect(screen.getByRole("link", { name: "Login / Sign up" }).dataset.prefetch).toBe("auto");
});

test("the navbar for a student never preloads the account pages", () => {
  render(
    <Navbar
      socialLinks={null}
      notificationCount={2}
      account={{ user: { name: "Rahul Sharma", phone: "+91 98765 43210" }, onLogout: vi.fn() }}
    />,
  );
  expectPrefetchOnlyForBuiltPages();
});

test("the mobile menu preloads built pages only", () => {
  render(
    <MobileMenu
      account={{ user: { name: "Rahul Sharma", phone: "+91 98765 43210" }, onLogout: vi.fn() }}
    />,
  );
  expectPrefetchOnlyForBuiltPages();
  // Outside an AuthProvider this is a visitor: "Book Now" leads to the login, which is built.
  const bookNow = screen.getByRole("link", { name: "Book Now", hidden: true });
  expect(bookNow).toHaveAttribute("href", "/login?next=/book");
  expect(bookNow.dataset.prefetch).toBe("auto");
});

test("the footer preloads built pages only", () => {
  render(<Footer />);
  expectPrefetchOnlyForBuiltPages();
});

test("the 404 page preloads built pages only", () => {
  render(<NotFound />);
  expectPrefetchOnlyForBuiltPages();
  expect(screen.getByRole("link", { name: "My bookings" }).dataset.prefetch).toBe("false");
  expect(screen.getByRole("link", { name: "Book a pick-up" }).dataset.prefetch).toBe("auto");
});
