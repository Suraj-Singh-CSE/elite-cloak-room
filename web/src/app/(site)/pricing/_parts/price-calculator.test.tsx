import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { formatRupees, settings } from "@elite-cloak-room/config";
import { expect, test } from "vitest";
import { calculatorItems, calculatorText } from "@/content/pricing";
import { calculatorRules } from "./calculator-rules";
import { PriceCalculator } from "./price-calculator";

const rules = calculatorRules(settings);

function renderCalculator(overrides: Partial<typeof rules> = {}) {
  render(
    <PriceCalculator
      rules={{ ...rules, ...overrides }}
      text={calculatorText}
      items={calculatorItems}
      bookHref="/book"
    />,
  );
}

function total() {
  return screen.getByText(calculatorText.total).nextElementSibling?.textContent;
}

test("starts with the Basic bundle at the Basic price", () => {
  renderCalculator();
  expect(total()).toBe(formatRupees(settings.plans.basic.pricePaise));
  expect(
    screen.getByRole("link", { name: `Book with ${settings.plans.basic.name}` }),
  ).toHaveAttribute("href", "/login?next=/book"); // visitors log in first
});

test("adding a bulky item and extra weeks changes the estimate", async () => {
  renderCalculator({ customPlanAvailable: false });
  const cooler = screen.getByRole("group", { name: calculatorItems.cooler!.name });
  await userEvent.click(within(cooler).getByRole("button", { name: /Add one/ }));
  const weeks = screen.getByRole("group", { name: calculatorText.extraWeeksTitle });
  await userEvent.click(within(weeks).getByRole("button", { name: /Add one/ }));
  expect(total()).toBe(
    formatRupees(
      settings.plans.basic.pricePaise +
        settings.itemPrices.bulkyPaise +
        settings.storage.extraWeekPaise,
    ),
  );
});

test("a count cannot go below zero", () => {
  renderCalculator();
  const cycle = screen.getByRole("group", { name: calculatorItems.cycle!.name });
  expect(within(cycle).getByRole("button", { name: /Remove one/ })).toBeDisabled();
});

test("switched-off options cannot be chosen", () => {
  renderCalculator({ sameDayPaise: null, packingPaise: null });
  expect(screen.getByRole("radio", { name: calculatorText.timingSameDay })).toBeDisabled();
  expect(screen.getByRole("switch", { name: calculatorText.packingTitle })).toBeDisabled();
});

test("switched-on options are added to the total", async () => {
  renderCalculator({ sameDayPaise: 5000, packingPaise: 7000 });
  await userEvent.click(screen.getByRole("radio", { name: calculatorText.timingSameDay }));
  await userEvent.click(screen.getByRole("switch", { name: calculatorText.packingTitle }));
  expect(total()).toBe(formatRupees(settings.plans.basic.pricePaise + 5000 + 7000));
});

test("removing every item asks for one", async () => {
  renderCalculator();
  for (const item of rules.items) {
    const group = screen.getByRole("group", { name: calculatorItems[item.id]!.name });
    const remove = within(group).getByRole("button", { name: /Remove one/ });
    while (!(remove as HTMLButtonElement).disabled) await userEvent.click(remove);
  }
  expect(screen.getByText(calculatorText.noItems)).toBeInTheDocument();
  expect(screen.queryByRole("link")).not.toBeInTheDocument();
});
