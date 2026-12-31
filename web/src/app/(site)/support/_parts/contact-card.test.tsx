import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import { ContactCard } from "./contact-card";

const base = { icon: null, title: "Call us", value: "+91 98765 43210" };

test("a confirmed detail gets a working link", () => {
  render(
    <ul>
      <ContactCard
        {...base}
        action={{
          label: "Call now",
          href: "tel:+919876543210",
          variant: "outline",
          unavailableText: "not available yet",
        }}
      />
    </ul>,
  );
  expect(screen.getByRole("link", { name: "Call now" })).toHaveAttribute(
    "href",
    "tel:+919876543210",
  );
});

test("a placeholder detail gets a button that cannot be used, and says why", () => {
  render(
    <ul>
      <ContactCard
        {...base}
        value="+91 XXXXX XXXXX"
        action={{ label: "Call now", variant: "outline", unavailableText: "not available yet" }}
      />
    </ul>,
  );
  expect(screen.queryByRole("link")).toBeNull();
  expect(screen.getByRole("button", { name: "Call now, not available yet" })).toBeDisabled();
});
