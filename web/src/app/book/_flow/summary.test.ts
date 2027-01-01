import { formatRupees, settings } from "@elite-cloak-room/config";
import { expect, test } from "vitest";
import { bookingText } from "@/content/booking";
import { draft, priced, testConfig } from "@/test/booking-fixtures";
import { bookingSummary } from "./summary";

const config = testConfig();
const basic = settings.plans.basic.pricePaise;
const bulky = settings.itemPrices.bulkyPaise;

test("before the price, the card shows the estimate of the pricing page", () => {
  const model = bookingSummary(draft(), null, config, bookingText);
  expect(model.source).toBe("estimate");
  expect(model.totalPaise).toBe(basic);
  expect(model.rows.map((row) => [row.id, row.value, row.amount])).toEqual([
    ["plan", "Basic Plan · 60 days", formatRupees(basic)],
    ["items", "Mattress, 2 pillows, medium box, trolley / bag, bucket", undefined],
    ["pickup", null, undefined],
    ["storage", null, undefined],
  ]);
});

test("the estimate counts add-ons, also unsaved ones of the step", () => {
  const saved = bookingSummary(draft({ addOns: { cycle: 1 } }), null, config, bookingText);
  expect(saved.totalPaise).toBe(basic + bulky);
  expect(saved.rows.find((row) => row.id === "add-ons")).toMatchObject({
    value: "Cycle × 1",
    amount: formatRupees(bulky),
  });
  const preview = bookingSummary(draft(), { addOns: { cycle: 2, cooler: 1 } }, config, bookingText);
  expect(preview.totalPaise).toBe(basic + 3 * bulky);
  expect(preview.rows.find((row) => row.id === "add-ons")?.value).toBe("Cooler × 1, Cycle × 2");
});

test("packing counts only while the switch of the settings is on", () => {
  const off = bookingSummary(draft(), { packing: true }, config, bookingText);
  expect(off.totalPaise).toBe(basic);
  const on = bookingSummary(
    draft(),
    { packing: true },
    testConfig({
      packing: { available: true, pricePaise: settings.packing.pricePaise },
      calculatorRules: { ...config.calculatorRules, packingPaise: settings.packing.pricePaise },
    }),
    bookingText,
  );
  expect(on.totalPaise).toBe(basic + settings.packing.pricePaise);
});

test("once priced, the card shows the API's lines and total only", () => {
  const model = bookingSummary(priced(), { addOns: { cycle: 5 } }, config, bookingText);
  expect(model.source).toBe("server");
  if (model.source !== "server") return;
  expect(model.totalPaise).toBe(85700);
  expect(model.lines.map((line) => line.label)).toEqual([
    "Basic Plan · 60 days",
    "Cycle × 1",
    "Pick-up & drop-off · Free",
  ]);
  expect(model.rows.every((row) => row.amount === undefined)).toBe(true);
  expect(model.rows.find((row) => row.id === "pickup")?.value).toBe(
    "BH-4, Room 512, LPU Campus · Sat 15 May · 11 AM – 1 PM",
  );
  expect(model.rows.find((row) => row.id === "storage")?.value).toBe(
    "60 days (15 May – 13 Jul) · Drop-off: decide later",
  );
});
