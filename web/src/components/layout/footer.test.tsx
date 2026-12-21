import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import { Footer } from "./footer";

const outsideLinks = () =>
  screen
    .getAllByRole("link")
    .map((link) => link.getAttribute("href"))
    .filter((href) => !href?.startsWith("/"));

test("placeholder contact details are text, not links", () => {
  render(
    <Footer
      contact={{
        phone: { text: "+91 XXXXX XXXXX", isPlaceholder: true },
        // Not marked as a placeholder, but still not a number that can be called.
        whatsapp: { text: "+91 XXXXX XXXXX", isPlaceholder: false },
        email: { text: "sample@example.com", isPlaceholder: true },
      }}
      socialProfiles={{ facebook: null, x: null, instagram: null }}
    />,
  );
  expect(screen.getByText("+91 XXXXX XXXXX")).toBeInTheDocument();
  expect(screen.getByText("sample@example.com")).toBeInTheDocument();
  expect(outsideLinks()).toEqual([]);
});

test("real contact details become links", () => {
  render(
    <Footer
      contact={{
        phone: { text: "+91 00000 00000", isPlaceholder: false },
        whatsapp: { text: "+91 00000 00000", isPlaceholder: false },
        email: { text: "sample@example.com", isPlaceholder: false },
      }}
      socialProfiles={{ facebook: "https://example.com/page", x: null, instagram: null }}
    />,
  );
  expect(outsideLinks()).toEqual([
    "tel:+910000000000",
    "https://wa.me/910000000000",
    "mailto:sample@example.com",
    "https://example.com/page",
    "https://wa.me/910000000000",
  ]);
  expect(screen.getByRole("link", { name: "Facebook (opens in a new tab)" })).toHaveAttribute(
    "rel",
    "noopener noreferrer",
  );
});
