import { settings } from "@elite-cloak-room/config";
import { describe, expect, test } from "vitest";
import { calculatorRules } from "./calculator-rules";
import { basicCounts, estimatePrice, type CalculatorRules, type EstimateInput } from "./estimate";

/* Made-up numbers, so the tests do not change when a price in the settings file does. */
const rules: CalculatorRules = {
  items: [
    { id: "mattress", name: "Mattress", size: "standard", canBeAddOn: false, includedInBasic: 1 },
    { id: "pillow", name: "Pillow", size: "standard", canBeAddOn: false, includedInBasic: 2 },
    { id: "box", name: "Box", size: "standard", canBeAddOn: true, includedInBasic: 1 },
    { id: "cooler", name: "Cooler", size: "bulky", canBeAddOn: true, includedInBasic: 0 },
  ],
  itemPricePaise: { standard: 10000, bulky: 25000 },
  basicPricePaise: 30000,
  includedDays: 60,
  extraWeekPaise: 5000,
  maxExtraWeeks: 4,
  sameDayPaise: 7500,
  packingPaise: 9900,
  customPlanAvailable: true,
};

function input(counts: Record<string, number>, rest: Partial<EstimateInput> = {}): EstimateInput {
  return { counts, sameDay: false, extraWeeks: 0, packing: false, ...rest };
}

describe("estimatePrice", () => {
  test("nothing chosen gives no estimate", () => {
    expect(estimatePrice(rules, input({}))).toEqual({ plan: null, reason: "no-items" });
    expect(estimatePrice(rules, input({ box: 0 }, { extraWeeks: 2 }))).toEqual({
      plan: null,
      reason: "no-items",
    });
  });

  test("the Basic bundle costs the plan price and shows the saving", () => {
    const estimate = estimatePrice(rules, input(basicCounts(rules)));
    expect(estimate).toMatchObject({
      plan: "basic",
      planPaise: 30000,
      extras: [],
      totalPaise: 30000,
      // 4 standard items at 10000 instead of 30000.
      savingsPaise: 10000,
    });
    expect(estimate.plan && estimate.included).toEqual([
      { id: "mattress", count: 1 },
      { id: "pillow", count: 2 },
      { id: "box", count: 1 },
    ]);
  });

  test("a few items cost less on the Custom plan", () => {
    const estimate = estimatePrice(rules, input({ box: 2 }));
    expect(estimate).toMatchObject({
      plan: "custom",
      planPaise: 20000,
      included: [{ id: "box", count: 2 }],
      totalPaise: 20000,
      savingsPaise: 0,
    });
  });

  test("a tie goes to Basic", () => {
    // Basic: 30000 + 0 extras. Custom: mattress + pillow + box = 30000.
    expect(estimatePrice(rules, input({ mattress: 1, pillow: 1, box: 1 })).plan).toBe("basic");
  });

  test("items beyond the Basic bundle are extras at the item price", () => {
    const estimate = estimatePrice(rules, input({ ...basicCounts(rules), box: 3, cooler: 1 }));
    expect(estimate).toMatchObject({
      plan: "basic",
      extras: [
        { id: "box", count: 2, paise: 20000 },
        { id: "cooler", count: 1, paise: 25000 },
      ],
      totalPaise: 30000 + 20000 + 25000,
      // One by one: 6 standard + 1 bulky = 85000.
      savingsPaise: 85000 - 75000,
    });
  });

  test("an item that cannot be added to Basic needs the Custom plan", () => {
    const counts = { ...basicCounts(rules), mattress: 2 };
    expect(estimatePrice(rules, input(counts))).toMatchObject({
      plan: "custom",
      planPaise: 2 * 10000 + 2 * 10000 + 10000,
    });
    expect(estimatePrice({ ...rules, customPlanAvailable: false }, input(counts))).toEqual({
      plan: null,
      reason: "needs-custom",
    });
  });

  test("without the Custom plan, Basic is used even when it costs more", () => {
    const estimate = estimatePrice({ ...rules, customPlanAvailable: false }, input({ box: 1 }));
    expect(estimate).toMatchObject({ plan: "basic", totalPaise: 30000, savingsPaise: 0 });
  });

  test("same day, extra weeks and packing are added", () => {
    const estimate = estimatePrice(
      rules,
      input(basicCounts(rules), { sameDay: true, extraWeeks: 3, packing: true }),
    );
    expect(estimate).toMatchObject({
      visitPaise: 7500,
      extraWeeks: 3,
      extraWeeksPaise: 15000,
      packingPaise: 9900,
      totalPaise: 30000 + 7500 + 15000 + 9900,
    });
  });

  test("switched-off options cost nothing even if chosen", () => {
    const estimate = estimatePrice(
      { ...rules, sameDayPaise: null, packingPaise: null },
      input(basicCounts(rules), { sameDay: true, packing: true }),
    );
    expect(estimate).toMatchObject({ visitPaise: 0, packingPaise: 0, totalPaise: 30000 });
  });

  test("counts and weeks are kept to whole numbers within the limits", () => {
    const estimate = estimatePrice(
      rules,
      input({ box: 1.7, cooler: -2, pillow: Number.NaN }, { extraWeeks: 99 }),
    );
    expect(estimate).toMatchObject({
      plan: "custom",
      included: [{ id: "box", count: 1 }],
      extraWeeks: 4,
      extraWeeksPaise: 20000,
      totalPaise: 10000 + 20000,
    });
  });

  test("every amount is a whole number of paise", () => {
    const estimate = estimatePrice(
      rules,
      input({ mattress: 1, pillow: 2, box: 5, cooler: 3 }, { sameDay: true, extraWeeks: 2 }),
    );
    if (estimate.plan === null) throw new Error("Expected an estimate");
    const amounts = [
      estimate.planPaise,
      estimate.visitPaise,
      estimate.extraWeeksPaise,
      estimate.packingPaise,
      estimate.totalPaise,
      estimate.savingsPaise,
      ...estimate.extras.map((extra) => extra.paise),
    ];
    expect(amounts.every(Number.isSafeInteger)).toBe(true);
  });
});

describe("with the settings file", () => {
  const real = calculatorRules(settings);

  test("starts with the Basic bundle at the Basic price", () => {
    const estimate = estimatePrice(real, input(basicCounts(real)));
    const bundleSize = settings.plans.basic.includes.reduce((n, { quantity }) => n + quantity, 0);
    expect(estimate).toMatchObject({
      plan: "basic",
      totalPaise: settings.plans.basic.pricePaise,
      savingsPaise: Math.max(
        bundleSize * settings.itemPrices.standardPaise - settings.plans.basic.pricePaise,
        0,
      ),
    });
  });

  test("follows the feature switches", () => {
    expect(real.customPlanAvailable).toBe(settings.features.customPlan);
    expect(real.sameDayPaise === null).toBe(!settings.features.sameDay);
    expect(real.packingPaise === null).toBe(!settings.features.packing);
  });
});
