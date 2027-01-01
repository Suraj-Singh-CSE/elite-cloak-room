import { readFileSync } from "node:fs";
import { expect, test } from "vitest";
import type { Settings } from "../src/settings.types.ts";
import { checkSettings } from "./check-settings.ts";
import { readSchema, settingsFile, typesFile } from "./files.ts";
import { typesFromSchema } from "./types-from-schema.ts";

const original = readFileSync(settingsFile, "utf8");

/** The problems found after a change to a copy of settings.json. */
function problemsAfter(change: (settings: Settings) => void): string[] {
  const settings = JSON.parse(original) as Settings;
  change(settings);
  return checkSettings(JSON.stringify(settings)).problems;
}

/** For values that the types do not allow, as a typing mistake in the file would give. */
const set = (target: object, name: string, value: unknown) => Object.assign(target, { [name]: value });

test("settings.json has no mistakes", () => {
  expect(checkSettings(original).problems).toEqual([]);
});

test("the types match the schema (if not, run: npm run types:config)", () => {
  expect(readFileSync(typesFile, "utf8")).toBe(typesFromSchema(readSchema()));
});

test("a broken file is explained", () => {
  expect(checkSettings('{ "business": ').problems).toEqual([
    expect.stringContaining("Often a comma or a quote is missing"),
  ]);
});

const shapeMistakes: [string, (settings: Settings) => void, string][] = [
  [
    "a negative price",
    ({ plans }) => set(plans.basic, "pricePaise", -100),
    "plans.basic.pricePaise: must be 0 or more, but it is -100.",
  ],
  [
    "a price in quotes",
    ({ plans }) => set(plans.basic, "pricePaise", "559"),
    'plans.basic.pricePaise: must be a whole number without quotes, but it is "559".',
  ],
  [
    "a price with decimals",
    ({ packing }) => set(packing, "pricePaise", 199.5),
    "packing.pricePaise: must be a whole number without quotes, but it is 199.5.",
  ],
  [
    "a missing value",
    ({ storage }) => set(storage, "includedDays", undefined),
    'storage: "includedDays" is missing. Add it back.',
  ],
  [
    "a discount above 100%",
    ({ discounts }) => set(discounts.earlyBird, "percent", 101),
    "discounts.earlyBird.percent: must be 100 or less, but it is 101.",
  ],
  [
    "a time slot without room for a visit",
    ({ visits }) => set(visits, "slotCapacity", 0),
    "visits.slotCapacity: must be 1 or more, but it is 0.",
  ],
  [
    "a missing time slot capacity",
    ({ visits }) => set(visits, "slotCapacity", undefined),
    'visits: "slotCapacity" is missing. Add it back.',
  ],
  [
    "an unknown word",
    ({ items }) => set(items[0]!, "size", "huge"),
    'must be one of "standard", "bulky", but it is "huge".',
  ],
  [
    "a phone number without a country code",
    ({ contact }) => set(contact, "phone", "9876543210"),
    'contact.phone: "9876543210" is not written the right way. Example: "+91 98765 43210".',
  ],
];

test.each(shapeMistakes)("%s is explained", (_, change, message) => {
  expect(problemsAfter(change)).toEqual([expect.stringContaining(message)]);
});

test("a misspelled name is explained", () => {
  expect(problemsAfter(({ packing }) => set(packing, "pricePase", 19900))).toEqual([
    'packing: "pricePase" is not a known name. Check the spelling. Allowed here: pricePaise.',
  ]);
});

const ruleMistakes: [string, (settings: Settings) => void, string][] = [
  [
    "an id used twice",
    ({ items }) => items.push({ ...items[0]!, id: "same" }, { ...items[0]!, id: "same" }),
    'items: the id "same" is used more than once.',
  ],
  [
    "an included item that does not exist",
    ({ plans }) => plans.basic.includes.push({ item: "piano", quantity: 1 }),
    'plans.basic.includes: "piano" is not in the items list.',
  ],
  [
    "an item included twice",
    ({ plans }) => plans.basic.includes.push(plans.basic.includes[0]!),
    "is listed twice. Use quantity instead.",
  ],
  [
    "a slot that ends before it starts",
    ({ visits }) => (visits.timeSlots = [{ id: "a", start: "11:00", end: "09:00" }]),
    "visits.timeSlots.a: the start (11:00) must be before the end (09:00).",
  ],
  [
    "slots that overlap",
    ({ visits }) =>
      (visits.timeSlots = [
        { id: "late", start: "10:30", end: "12:00" },
        { id: "early", start: "09:00", end: "11:00" },
      ]),
    'visits.timeSlots: "early" (09:00–11:00) and "late" (10:30–12:00) overlap.',
  ],
  [
    "support that closes before it opens",
    ({ support }) =>
      (support.hours = [{ id: "a", days: ["mon"], opens: "10:00", closes: "10:00" }]),
    "support.hours.a: the opening time (10:00) must be before the closing time (10:00).",
  ],
  [
    "a day listed twice",
    ({ support }) =>
      (support.hours = [{ id: "a", days: ["mon", "mon"], opens: "10:00", closes: "11:00" }]),
    'support.hours: "mon" is listed more than once.',
  ],
  [
    "a smallest group above the largest",
    ({ plans }) => Object.assign(plans.group, { minPeople: 5, maxPeople: 4 }),
    "plans.group: minPeople (5) must not be more than maxPeople (4).",
  ],
  [
    "a refund time that is the wrong way round",
    ({ cancellation }) => (cancellation.refundWorkingDays = { min: 7, max: 5 }),
    "cancellation.refundWorkingDays: min (7) must not be more than max (5).",
  ],
  [
    "a price written in rupees",
    ({ plans }) => (plans.basic.pricePaise = 559),
    "plans.basic.pricePaise: 559 paise is only ₹5.59. For ₹559, write 55900.",
  ],
  [
    "null that is not in the unconfirmed list",
    (settings) => {
      settings.contact.phone = null;
      settings.unconfirmed = settings.unconfirmed.filter(({ path }) => path !== "contact.phone");
    },
    "contact.phone: is null (not known yet), but it is not in the unconfirmed list.",
  ],
  [
    "an unconfirmed path that does not exist",
    ({ unconfirmed }) => unconfirmed.push({ path: "contact.fone", question: "?" }),
    'unconfirmed: "contact.fone" does not exist in this file.',
  ],
  [
    "a path listed twice",
    ({ unconfirmed }) =>
      unconfirmed.push({ path: "tax", question: "?" }, { path: "tax", question: "?" }),
    'unconfirmed: "tax" is listed more than once.',
  ],
  ...["discounts", "discounts.referral", "discounts.referral.friendDiscountPaise"].map(
    (path): [string, (settings: Settings) => void, string] => [
      `a feature that needs a value in ${path}, which is not confirmed,`,
      (settings) => {
        settings.unconfirmed = settings.unconfirmed.filter(
          (entry) => !entry.path.startsWith("discounts"),
        );
        settings.unconfirmed.push({ path, question: "?" });
        settings.features.referral = true;
      },
      `features.referral: cannot be true yet, because "${path}" is not confirmed.`,
    ],
  ),
];

test.each(ruleMistakes)("%s is explained", (_, change, message) => {
  expect(problemsAfter(change)).toContainEqual(expect.stringContaining(message));
});

test("a feature can be on when what it needs is confirmed", () => {
  const problems = problemsAfter((settings) => {
    settings.unconfirmed = settings.unconfirmed.filter(
      ({ path }) => !path.startsWith("discounts"),
    );
    settings.features.referral = true;
  });
  expect(problems).toEqual([]);
});

test("an entry in a list is found by its id", () => {
  const problems = problemsAfter((settings) => {
    settings.locations.push({ ...settings.locations[0]!, id: "new-campus" });
    settings.unconfirmed.push({ path: "locations.new-campus.name", question: "?" });
  });
  expect(problems).toEqual([]);
});
