import { expect, test } from "vitest";
import { describeItems } from "./describe-items";

const words = {
  mattress: { short: "mattress", shortPlural: "mattresses" },
  pillow: { short: "pillow", shortPlural: "pillows" },
  box: { short: "box", shortPlural: "boxes" },
};

test("lists the items with their counts, starting with a capital", () => {
  expect(
    describeItems(
      [
        { id: "mattress", count: 1 },
        { id: "pillow", count: 2 },
        { id: "box", count: 1 },
      ],
      words,
    ),
  ).toBe("Mattress, 2 pillows, box");
});

test("uses the plural from 2 on, and the id for an unknown item", () => {
  expect(describeItems([{ id: "box", count: 3 }], words)).toBe("3 boxes");
  expect(describeItems([{ id: "lamp", count: 1 }], words)).toBe("Lamp");
});

test("an empty list gives an empty text", () => {
  expect(describeItems([], words)).toBe("");
});
