import { render, screen, within } from "@testing-library/react";
import { expect, test } from "vitest";
import { aboutPresence } from "@/content/about";
import type { Location } from "./presence";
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

test("a live campus gets a card, and no coming-soon list is shown without such places", () => {
  render(<PresenceSection text={aboutPresence} locations={[lpu]} />);
  expect(screen.getByRole("heading", { level: 2, name: "Our Presence" })).toBeInTheDocument();
  expect(screen.getByText("LPU Campus, Punjab")).toBeInTheDocument();
  expect(screen.queryByText("Jaipur")).not.toBeInTheDocument();
});

test("places that are coming soon are listed from the settings", () => {
  render(<PresenceSection text={aboutPresence} locations={[lpu, jaipur]} />);
  expect(screen.getByText("Jaipur")).toBeInTheDocument();
});

test("Notify me goes to the support page and asks for no data here", () => {
  const { container } = render(<PresenceSection text={aboutPresence} locations={[lpu]} />);
  expect(screen.getByRole("link", { name: "Notify me" })).toHaveAttribute("href", "/support");
  expect(container.querySelector("input, form")).toBeNull();
  const legend = screen.getByRole("list", { name: "Map legend" });
  expect(within(legend).getByText("Live · LPU Campus, Punjab")).toBeInTheDocument();
});
