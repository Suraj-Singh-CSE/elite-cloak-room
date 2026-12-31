import type { Settings } from "@elite-cloak-room/config";
import type { CalculatorRules } from "./estimate";

/**
 * The few settings the price calculator needs. The page reads them on the server and passes only
 * these to the calculator, which runs in the browser.
 */
export function calculatorRules(settings: Settings): CalculatorRules {
  const { features } = settings;
  const included = new Map(
    settings.plans.basic.includes.map(({ item, quantity }) => [item, quantity]),
  );

  return {
    items: settings.items.map(({ id, name, size, canBeAddOn }) => ({
      id,
      name,
      size,
      canBeAddOn,
      includedInBasic: included.get(id) ?? 0,
    })),
    itemPricePaise: {
      standard: settings.itemPrices.standardPaise,
      bulky: settings.itemPrices.bulkyPaise,
    },
    basicPricePaise: settings.plans.basic.pricePaise,
    includedDays: settings.storage.includedDays,
    extraWeekPaise: settings.storage.extraWeekPaise,
    maxExtraWeeks: settings.storage.maxExtraWeeks,
    sameDayPaise: features.sameDay ? settings.visits.sameDayPaise : null,
    packingPaise: features.packing ? settings.packing.pricePaise : null,
    customPlanAvailable: features.customPlan,
  };
}
