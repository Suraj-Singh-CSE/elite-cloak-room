import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import type { Location } from "@/lib/presence";
import { routes } from "@/lib/routes";
import { PresenceSection } from "./presence-section";

const lpu: Location = {
  id: "lpu",
  name: "LPU Campus",
  city: "Phagwara",
  state: "Punjab",
  status: "live",
};
const jaipur: Location = {
  id: "jaipur",
  name: "Jaipur",
  city: "Jaipur",
  state: "Rajasthan",
  status: "coming-soon",
};
const support = { href: routes.support, destination: "support" } as const;

test("a live campus gets a card and a legend entry, with no coming-soon list without such places", () => {
  render(<PresenceSection locations={[lpu]} notify={support} />);
  expect(screen.getByRole("heading", { level: 2, name: "Our Presence" })).toBeInTheDocument();
  expect(screen.getByText("LPU Campus, Punjab")).toBeInTheDocument();
  expect(screen.getByText("Live · LPU Campus, Punjab")).toBeInTheDocument();
  expect(screen.queryByText("Jaipur")).not.toBeInTheDocument();
});

test("places that are coming soon are listed from the settings", () => {
  render(<PresenceSection locations={[lpu, jaipur]} notify={support} />);
  expect(screen.getByText("Jaipur")).toBeInTheDocument();
});

test("Notify me says where it goes and asks for no data on the page", () => {
  const { container } = render(<PresenceSection locations={[lpu]} notify={support} />);
  const link = screen.getByRole("link", { name: "Notify me — opens our support page" });
  expect(link).toHaveAttribute("href", "/support");
  expect(container.querySelector("input, form")).toBeNull();
});

test("Notify me names WhatsApp when it opens WhatsApp", () => {
  render(
    <PresenceSection
      locations={[lpu]}
      notify={{ href: "https://wa.me/919876543210", destination: "whatsapp" }}
    />,
  );
  expect(screen.getByRole("link", { name: "Notify me — opens WhatsApp" })).toHaveAttribute(
    "href",
    "https://wa.me/919876543210",
  );
});
