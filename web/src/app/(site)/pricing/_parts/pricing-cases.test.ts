import { settings, type Settings } from "@elite-cloak-room/config";
import pricingCases from "@elite-cloak-room/config/pricing-cases.json";
import { describe, expect, test } from "vitest";
import { calculatorRules } from "./calculator-rules";
import { estimatePrice } from "./estimate";

/*
 * The test vectors shared with the server (packages/config/pricing-cases.json, also run by
 * PricingCasesTest in the backend). Every case the pricing page can show must give the same amounts
 * here as on the server; a case it cannot show says why in websiteSkip.
 */

type Line = { kind: string; label: string; quantity: number; unitPaise: number; amountPaise: number };

type PricingCase = {
  name: string;
  override?: Record<string, unknown>;
  input: {
    plan: string;
    locationId: string;
    addOns: Record<string, number>;
    packing: boolean;
    extraWeeks: number;
    pickupDate: string;
    referral: boolean;
  };
  expected?: {
    lines: Line[];
    addOnItems: { itemId: string; quantity: number; unitPricePaise: number }[];
    subtotalPaise: number;
    discountPaise: number;
    totalPaise: number;
  };
  expectedError?: string;
  websiteSkip?: string;
};

const { today, cases } = pricingCases as unknown as { today: string; cases: PricingCase[] };

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** Objects are merged key by key; anything else, arrays included, is replaced. */
function merge(base: unknown, override: unknown): unknown {
  if (!isObject(base) || !isObject(override)) return override;
  const merged: Record<string, unknown> = { ...base };
  for (const [key, value] of Object.entries(override)) merged[key] = merge(base[key], value);
  return merged;
}

function amountOf(expected: NonNullable<PricingCase["expected"]>, kind: string): number {
  return expected.lines
    .filter((line) => line.kind === kind)
    .reduce((total, line) => total + line.amountPaise, 0);
}

describe("the pricing page agrees with the server's price", () => {
  test("the file has cases the pricing page can show", () => {
    expect(cases.filter((c) => !c.websiteSkip && c.expected).length).toBeGreaterThanOrEqual(8);
    for (const c of cases) {
      if (c.websiteSkip !== undefined) expect(c.websiteSkip.trim()).not.toBe("");
    }
  });

  for (const c of cases.filter((c) => !c.websiteSkip)) {
    test(c.name, () => {
      const merged = merge(settings, c.override ?? {}) as Settings;
      const rules = calculatorRules(merged);
      const counts: Record<string, number> = {};
      for (const { item, quantity } of merged.plans.basic.includes) counts[item] = quantity;
      for (const [item, quantity] of Object.entries(c.input.addOns)) {
        counts[item] = (counts[item] ?? 0) + quantity;
      }
      const estimate = estimatePrice(rules, {
        counts,
        sameDay: c.input.pickupDate === today,
        extraWeeks: c.input.extraWeeks,
        packing: c.input.packing,
      });

      if (c.expected === undefined) {
        // The server refuses the choice, so the page must not show a Basic price for it either.
        expect(estimate.plan).not.toBe("basic");
        return;
      }
      const expected = c.expected;
      expect(estimate.plan).toBe("basic");
      if (estimate.plan === null) return;
      expect(estimate.planPaise).toBe(amountOf(expected, "PLAN"));
      expect(estimate.extras).toEqual(
        expected.addOnItems.map((item) => ({
          id: item.itemId,
          count: item.quantity,
          paise: item.quantity * item.unitPricePaise,
        })),
      );
      expect(estimate.visitPaise).toBe(amountOf(expected, "SAME_DAY_FEE"));
      expect(estimate.extraWeeksPaise).toBe(amountOf(expected, "EXTRA_WEEKS"));
      expect(estimate.packingPaise).toBe(amountOf(expected, "PACKING"));
      expect(estimate.totalPaise).toBe(expected.totalPaise);
    });
  }
});
