import { describe, expect, it } from "vitest";
import { formatRupees, settings, type Settings } from "@elite-cloak-room/config";
import { routes } from "@/lib/routes";
import {
  addOnsLine,
  earlyBirdText,
  groupSavingPercent,
  includedItemLabel,
  landingPlans,
} from "./landing-data";

/** The real settings with some switches changed. */
function withFeatures(features: Partial<Settings["features"]>): Settings {
  return { ...settings, features: { ...settings.features, ...features } };
}

const allOn = withFeatures({
  groupBooking: true,
  customPlan: true,
  packing: true,
  sameDay: true,
  earlyBird: true,
});
const allOff = withFeatures({
  groupBooking: false,
  customPlan: false,
  packing: false,
  sameDay: false,
  earlyBird: false,
});

function plan(source: Settings, id: string) {
  const found = landingPlans(source).find((card) => card.id === id);
  if (!found) throw new Error(`No ${id} plan`);
  return found;
}

describe("includedItemLabel", () => {
  it("names one item, or up to a number of them", () => {
    expect(includedItemLabel(settings, "mattress", 1)).toBe("1 mattress");
    expect(includedItemLabel(settings, "pillow", 2)).toBe("Up to 2 pillows");
  });
});

describe("landingPlans", () => {
  it("lists Basic, Group and Custom, with Basic featured", () => {
    const plans = landingPlans(settings);
    expect(plans.map((card) => card.id)).toEqual(["basic", "group", "custom"]);
    expect(plans.map((card) => Boolean(card.featured))).toEqual([true, false, false]);
  });

  it("takes Basic's price, days and items from the settings", () => {
    const basic = plan(settings, "basic");
    expect(basic.pricePaise).toBe(settings.plans.basic.pricePaise);
    expect(basic.priceUnit).toBe(`/ ${settings.storage.includedDays} days`);
    expect(basic.features).toHaveLength(settings.plans.basic.includes.length + 1);
    expect(basic.features.at(-1)).toContain(`${settings.visits.freeFromDaysAhead}+ days ahead`);
    expect(basic.action.href).toBe(routes.book);
  });

  it("takes Group's and Custom's prices from the settings", () => {
    expect(plan(settings, "group").pricePaise).toBe(settings.plans.group.pricePerPersonPaise);
    expect(plan(settings, "custom").pricePaise).toBe(settings.itemPrices.standardPaise);
  });

  it("works out the Group saving from the two prices", () => {
    const { basic, group } = settings.plans;
    const expected = Math.floor((1 - group.pricePerPersonPaise / basic.pricePaise) * 100);
    expect(groupSavingPercent(settings)).toBe(expected);
    expect(plan(allOn, "group").badge).toBe(`Save ${expected}%`);
  });

  it("offers Group and Custom for booking while they are switched on", () => {
    for (const id of ["group", "custom"]) {
      expect(plan(allOn, id).action.href).toBe(routes.book);
      expect(plan(allOn, id).badge).not.toBe("Coming soon");
    }
    expect(plan(allOn, "custom").features).toContain("Add packing service");
  });

  it("marks Group and Custom as coming soon while they are switched off", () => {
    for (const id of ["group", "custom"]) {
      expect(plan(allOff, id).badge).toBe("Coming soon");
      expect(plan(allOff, id).action).toEqual({ label: "See all plans", href: routes.pricing });
    }
    expect(plan(allOff, "custom").features).not.toContain("Add packing service");
  });

  it("names the bulky items from the settings", () => {
    expect(plan(settings, "custom").features).toContain(
      "Bulky items (cooler, cycle) supported",
    );
  });
});

describe("addOnsLine", () => {
  it("lists only the add-ons that are switched on", () => {
    const { itemPrices, storage, packing, visits } = settings;
    expect(addOnsLine(allOff)).toBe(
      `Add-ons: extra box/bag ${formatRupees(itemPrices.standardPaise)} · cooler ${formatRupees(itemPrices.bulkyPaise)} · extend ${formatRupees(storage.extraWeekPaise)}/week`,
    );
    const line = addOnsLine(allOn);
    expect(line).toContain(`packing ${formatRupees(packing.pricePaise)}`);
    expect(line).toContain(`same-day ${formatRupees(visits.sameDayPaise ?? 0)}`);
  });
});

describe("earlyBirdText", () => {
  it("is shown only while the early bird is switched on", () => {
    const { fromDaysAhead, percent } = settings.discounts.earlyBird;
    expect(earlyBirdText(allOff)).toBeNull();
    expect(earlyBirdText(allOn)).toBe(
      `Early-bird: book ${fromDaysAhead}+ days before semester end and save ${percent}%`,
    );
  });
});
