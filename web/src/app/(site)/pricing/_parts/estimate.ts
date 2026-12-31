/*
 * The maths of the price calculator on the Pricing page. It only gives an estimate to display: the
 * backend works out what is charged. Every amount is a whole number of paise.
 */

export type ItemSize = "standard" | "bulky";

export type CalculatorItem = {
  id: string;
  name: string;
  size: ItemSize;
  /** true if more of it can be added to a Basic plan, at the item price. */
  canBeAddOn: boolean;
  /** How many the Basic plan includes; 0 if none. */
  includedInBasic: number;
};

/** The values the calculator needs, taken from packages/config by the page. */
export type CalculatorRules = {
  items: readonly CalculatorItem[];
  itemPricePaise: Record<ItemSize, number>;
  basicPricePaise: number;
  includedDays: number;
  extraWeekPaise: number;
  maxExtraWeeks: number;
  /** null while same-day visits are switched off. */
  sameDayPaise: number | null;
  /** null while the packing service is switched off. */
  packingPaise: number | null;
  /** false while the Custom plan is switched off. */
  customPlanAvailable: boolean;
};

export type EstimateInput = {
  /** How many of each item, by item id. Missing items count as 0. */
  counts: Readonly<Record<string, number>>;
  sameDay: boolean;
  extraWeeks: number;
  packing: boolean;
};

export type ItemCount = { id: string; count: number };
export type ExtraItem = ItemCount & { paise: number };

export type PlanEstimate = {
  plan: "basic" | "custom";
  /** Basic: the plan price. Custom: every item at its item price. */
  planPaise: number;
  /** Items covered by planPaise. */
  included: ItemCount[];
  /** Items beyond what Basic includes, each at its item price. Always empty for Custom. */
  extras: ExtraItem[];
  /** 0 unless a same-day pick-up is chosen. */
  visitPaise: number;
  extraWeeks: number;
  extraWeeksPaise: number;
  packingPaise: number;
  totalPaise: number;
  /** How much less the Basic plan costs than the same items one by one. 0 for Custom. */
  savingsPaise: number;
};

export type Estimate =
  | PlanEstimate
  /**
   * no-items: nothing chosen yet. needs-custom: the items do not fit a Basic plan (such as two
   * mattresses) and the Custom plan is switched off.
   */
  | { plan: null; reason: "no-items" | "needs-custom" };

/** A whole number from 0 to max; anything else becomes the nearest such number. */
function clampCount(value: number, max = Number.MAX_SAFE_INTEGER): number {
  if (!Number.isFinite(value)) return 0;
  return Math.min(Math.max(Math.floor(value), 0), max);
}

function findItem(rules: CalculatorRules, id: string): CalculatorItem {
  return rules.items.find((item) => item.id === id)!;
}

function itemPrice(rules: CalculatorRules, item: CalculatorItem): number {
  return rules.itemPricePaise[item.size];
}

/** Extras on top of a Basic plan, or null if an item cannot be added to Basic. */
function basicExtras(rules: CalculatorRules, counted: ItemCount[]): ExtraItem[] | null {
  const extras: ExtraItem[] = [];
  for (const { id, count } of counted) {
    const item = findItem(rules, id);
    const extra = count - item.includedInBasic;
    if (extra <= 0) continue;
    if (!item.canBeAddOn) return null;
    extras.push({ id, count: extra, paise: extra * itemPrice(rules, item) });
  }
  return extras;
}

function sum(values: readonly number[]): number {
  return values.reduce((total, value) => total + value, 0);
}

/**
 * Picks the cheaper of the Basic and Custom plans for the chosen items, and adds the visit, extra
 * weeks and packing. Ties go to Basic.
 */
export function estimatePrice(rules: CalculatorRules, input: EstimateInput): Estimate {
  const counted: ItemCount[] = rules.items
    .map((item) => ({ id: item.id, count: clampCount(input.counts[item.id] ?? 0) }))
    .filter(({ count }) => count > 0);

  if (counted.length === 0) return { plan: null, reason: "no-items" };

  const itemByItemPaise = sum(
    counted.map(({ id, count }) => count * itemPrice(rules, findItem(rules, id))),
  );

  const extras = basicExtras(rules, counted);
  const basicItemsPaise =
    extras === null ? null : rules.basicPricePaise + sum(extras.map((e) => e.paise));
  const customItemsPaise = rules.customPlanAvailable ? itemByItemPaise : null;

  let chosen: Pick<PlanEstimate, "plan" | "planPaise" | "included" | "extras" | "savingsPaise">;
  if (
    basicItemsPaise !== null &&
    (customItemsPaise === null || basicItemsPaise <= customItemsPaise)
  ) {
    chosen = {
      plan: "basic",
      planPaise: rules.basicPricePaise,
      included: counted
        .map(({ id, count }) => ({
          id,
          count: Math.min(count, findItem(rules, id).includedInBasic),
        }))
        .filter(({ count }) => count > 0),
      extras: extras!,
      savingsPaise: Math.max(itemByItemPaise - basicItemsPaise, 0),
    };
  } else if (customItemsPaise !== null) {
    chosen = {
      plan: "custom",
      planPaise: customItemsPaise,
      included: counted,
      extras: [],
      savingsPaise: 0,
    };
  } else {
    return { plan: null, reason: "needs-custom" };
  }

  const visitPaise = input.sameDay && rules.sameDayPaise !== null ? rules.sameDayPaise : 0;
  const extraWeeks = clampCount(input.extraWeeks, rules.maxExtraWeeks);
  const extraWeeksPaise = extraWeeks * rules.extraWeekPaise;
  const packingPaise = input.packing && rules.packingPaise !== null ? rules.packingPaise : 0;

  return {
    ...chosen,
    visitPaise,
    extraWeeks,
    extraWeeksPaise,
    packingPaise,
    totalPaise:
      chosen.planPaise +
      sum(chosen.extras.map((extra) => extra.paise)) +
      visitPaise +
      extraWeeksPaise +
      packingPaise,
  };
}

/** The counts the calculator starts with: exactly what the Basic plan includes. */
export function basicCounts(rules: CalculatorRules): Record<string, number> {
  return Object.fromEntries(rules.items.map((item) => [item.id, item.includedInBasic]));
}
