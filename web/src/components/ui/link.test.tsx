import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import { Link } from "./link";

test("links to other websites keep the caller's rel and add the safe values", () => {
  render(
    <Link href="https://example.com" rel="nofollow">
      Partner
    </Link>,
  );
  const link = screen.getByRole("link", { name: "Partner" });
  expect(link).toHaveAttribute("target", "_blank");
  expect(link).toHaveAttribute("rel", "nofollow noopener noreferrer");
});

test.each(["/terms", "#faq", "mailto:hello@example.com", "tel:+910000000000"])(
  "%s opens in the same tab",
  (href) => {
    render(<Link href={href}>Open</Link>);
    expect(screen.getByRole("link", { name: "Open" })).not.toHaveAttribute("target");
  },
);
