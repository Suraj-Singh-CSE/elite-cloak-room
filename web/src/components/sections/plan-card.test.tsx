import { readdirSync, readFileSync } from "node:fs";
import { render, screen } from "@testing-library/react";
import { formatRupees, settings } from "@elite-cloak-room/config";
import { expect, test } from "vitest";
import { PlanCard } from "./plan-card";

const basic = settings.plans.basic;

test("shows the price it is given, formatted from paise", () => {
  render(
    <PlanCard
      name={`${basic.name} Plan`}
      pricePaise={basic.pricePaise}
      priceUnit="/ 60 days"
      features={["1 mattress"]}
      action={{ label: "Choose Basic", href: "/book" }}
    />,
  );
  expect(screen.getByText(formatRupees(basic.pricePaise))).toBeInTheDocument();
  expect(screen.getByText("/ 60 days")).toBeInTheDocument();
});

test("a prefix goes before the price", () => {
  render(
    <PlanCard
      name="Custom Plan"
      pricePaise={settings.itemPrices.standardPaise}
      pricePrefix="From"
      features={[]}
      action={{ label: "Build my plan", href: "/book" }}
    />,
  );
  expect(
    screen.getByText(`From ${formatRupees(settings.itemPrices.standardPaise)}`),
  ).toBeInTheDocument();
});

test("the plan name is a heading, the features a list and the action a link", () => {
  render(
    <PlanCard
      name="Group Plan"
      badge="Save 10%"
      pricePaise={settings.plans.group.pricePerPersonPaise}
      features={["One pick-up for the room", "Separate drop-off dates"]}
      action={{ label: "Book with roommates", href: "/book" }}
    />,
  );
  expect(screen.getByRole("heading", { level: 3, name: "Group Plan" })).toBeInTheDocument();
  expect(screen.getAllByRole("listitem")).toHaveLength(2);
  expect(screen.getByText("Save 10%")).toBeInTheDocument();
  // A visitor goes to the login first, then continues to /book.
  expect(screen.getByRole("link", { name: "Book with roommates" })).toHaveAttribute(
    "href",
    "/login?next=/book",
  );
});

test("without an address, the action is a disabled button", () => {
  render(
    <PlanCard
      name="Group Plan"
      pricePaise={settings.plans.group.pricePerPersonPaise}
      features={[]}
      action={{ label: "Coming soon" }}
    />,
  );
  expect(screen.getByRole("button", { name: "Coming soon" })).toBeDisabled();
  expect(screen.queryByRole("link")).not.toBeInTheDocument();
});

test("no section component contains a price", () => {
  // Prices come from packages/config through props, so a "₹" followed by a digit means one was typed.
  const folder = "src/components/sections";
  const offenders = readdirSync(folder)
    .filter((file) => file.endsWith(".tsx") && !file.endsWith(".test.tsx"))
    .filter((file) => /₹\s*\d/.test(readFileSync(`${folder}/${file}`, "utf8")));
  expect(offenders).toEqual([]);
});
