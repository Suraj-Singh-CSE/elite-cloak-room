import type { ItemCount } from "./estimate";

export type ItemWords = { short: string; shortPlural: string };

/** "Mattress, 2 pillows, box": a short list of counted items, as in the calculator's estimate. */
export function describeItems(
  items: readonly ItemCount[],
  words: Readonly<Record<string, ItemWords>>,
): string {
  const text = items
    .map(({ id, count }) => {
      const word = words[id] ?? { short: id, shortPlural: id };
      return count === 1 ? word.short : `${count} ${word.shortPlural}`;
    })
    .join(", ");
  return text.charAt(0).toUpperCase() + text.slice(1);
}
