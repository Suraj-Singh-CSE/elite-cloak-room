import { formatRupees } from "../src/money.ts";
import type { SettingsPath } from "../src/paths.ts";
import type { Settings } from "../src/settings.types.ts";
import { amounts, walk } from "./walk.ts";

/** The values each feature uses. A feature may be on only when all of them are confirmed. */
export const featureNeeds: Record<keyof Settings["features"], SettingsPath[]> = {
  groupBooking: ["plans.group", "plans.basic.includes"],
  customPlan: ["itemPrices"],
  packing: ["packing.pricePaise"],
  sameDay: ["visits.sameDayPaise"],
  earlyBird: ["discounts.earlyBird"],
  referral: ["discounts.referral"],
  onlinePayment: ["cancellation", "tax"],
  googleLogin: [],
};

/** Values that may be null without being in the unconfirmed list. */
const optionalValues: SettingsPath[] = [
  "contact.socialProfiles.facebook",
  "contact.socialProfiles.x",
  "contact.socialProfiles.instagram",
];

/** Rules that a schema cannot express. Returns one plain sentence for each problem. */
export function checkRules(settings: Settings): string[] {
  return [
    ...checkIds(settings),
    ...checkIncludedItems(settings),
    ...checkTimes(settings),
    ...checkRanges(settings),
    ...checkAmounts(settings),
    ...checkUnconfirmed(settings),
    ...checkFeatures(settings),
  ];
}

function repeated(values: string[]): string[] {
  return [...new Set(values.filter((value, index) => values.indexOf(value) !== index))];
}

function checkIds({ items, locations, visits, support }: Settings): string[] {
  const lists = {
    items,
    locations,
    "visits.timeSlots": visits.timeSlots,
    "support.hours": support.hours,
  };
  return Object.entries(lists).flatMap(([path, list]) =>
    repeated(list.map(({ id }) => id)).map(
      (id) => `${path}: the id "${id}" is used more than once. Give each entry its own id.`,
    ),
  );
}

function checkIncludedItems({ items, plans }: Settings): string[] {
  const known = items.map(({ id }) => id);
  const included = plans.basic.includes.map(({ item }) => item);
  return [
    ...included
      .filter((id) => !known.includes(id))
      .map(
        (id) =>
          `plans.basic.includes: "${id}" is not in the items list. Known items: ${known.join(", ")}.`,
      ),
    ...repeated(included).map(
      (id) => `plans.basic.includes: "${id}" is listed twice. Use quantity instead.`,
    ),
  ];
}

// Times are written as "09:00", so comparing them as text gives the right order.
function checkTimes({ visits, support }: Settings): string[] {
  const slots = [...visits.timeSlots].sort((a, b) => a.start.localeCompare(b.start));
  return [
    ...slots
      .filter(({ start, end }) => start >= end)
      .map(
        ({ id, start, end }) =>
          `visits.timeSlots.${id}: the start (${start}) must be before the end (${end}).`,
      ),
    ...slots.flatMap((slot, index) => {
      const next = slots[index + 1];
      return next && next.start < slot.end
        ? [
            `visits.timeSlots: "${slot.id}" (${slot.start}–${slot.end}) and "${next.id}" (${next.start}–${next.end}) overlap.`,
          ]
        : [];
    }),
    ...support.hours
      .filter(({ opens, closes }) => opens >= closes)
      .map(
        ({ id, opens, closes }) =>
          `support.hours.${id}: the opening time (${opens}) must be before the closing time (${closes}).`,
      ),
    ...repeated(support.hours.flatMap(({ days }) => days)).map(
      (day) => `support.hours: "${day}" is listed more than once.`,
    ),
  ];
}

function checkRanges({ plans, cancellation }: Settings): string[] {
  const { minPeople, maxPeople } = plans.group;
  const { min, max } = cancellation.refundWorkingDays;
  return [
    ...(minPeople > maxPeople
      ? [`plans.group: minPeople (${minPeople}) must not be more than maxPeople (${maxPeople}).`]
      : []),
    ...(min > max
      ? [`cancellation.refundWorkingDays: min (${min}) must not be more than max (${max}).`]
      : []),
  ];
}

/** Catches the easiest mistake: writing 559 for ₹559, which means ₹5.59. */
function checkAmounts(settings: Settings): string[] {
  return amounts(settings)
    .filter(({ paise }) => paise > 0 && paise < 1000)
    .map(
      ({ path, paise }) =>
        `${path}: ${paise} paise is only ${formatRupees(paise)}. For ${formatRupees(paise * 100)}, write ${paise * 100}.`,
    );
}

function checkUnconfirmed({ unconfirmed, ...values }: Settings): string[] {
  const listed = unconfirmed.map(({ path }) => path);
  const all = walk(values);
  const known = all.map(({ path }) => path);
  return [
    ...listed
      .filter((path) => !known.includes(path))
      .map((path) => `unconfirmed: "${path}" does not exist in this file. Check the spelling.`),
    ...repeated(listed).map((path) => `unconfirmed: "${path}" is listed more than once.`),
    ...all
      .filter(({ path, value }) => value === null && !listed.includes(path))
      .filter(({ path }) => !optionalValues.some((optional) => optional === path))
      .map(
        ({ path }) =>
          `${path}: is null (not known yet), but it is not in the unconfirmed list. Fill it in, or add it to the list with a question for the client.`,
      ),
  ];
}

function checkFeatures({ features, unconfirmed }: Settings): string[] {
  const overlaps = (a: string, b: string) =>
    a === b || a.startsWith(`${b}.`) || b.startsWith(`${a}.`);
  return Object.entries(featureNeeds).flatMap(([feature, needs]) => {
    if (!features[feature as keyof Settings["features"]]) return [];
    return unconfirmed
      .filter(({ path }) => needs.some((need) => overlaps(need, path)))
      .map(
        ({ path }) =>
          `features.${feature}: cannot be true yet, because "${path}" is not confirmed. Confirm it first, or set the feature to false.`,
      );
  });
}
