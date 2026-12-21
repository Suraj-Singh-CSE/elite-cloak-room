import { readFileSync } from "node:fs";
import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import { toHex } from "./measured";
import { colourGroups, radiusClasses, shadowNames, textClasses } from "./token-names";
import { Colours, SpacingRadiusShadows, Typography } from "./tokens";

// The tests run in the web folder.
const css = readFileSync("src/styles/tokens.css", "utf8");

/** The names of all tokens of one kind: "color" gives navy, coral and so on. */
function tokenNames(kind: string) {
  const declarations = css.matchAll(new RegExp(`^\\s*--${kind}-([a-z0-9-]+):`, "gm"));
  return Array.from(declarations, ([, name = ""]) => name).filter((name) => !name.includes("--"));
}

test("every colour in tokens.css is on the sheet", () => {
  const names = tokenNames("color");
  expect(names).toContain("navy");
  render(<Colours />);
  const missing = names.filter((name) => !screen.queryByText(name));
  expect(missing).toEqual([]);
});

test("every font size, radius and shadow in tokens.css is on the sheet", () => {
  render(
    <>
      <Typography />
      <SpacingRadiusShadows />
    </>,
  );
  const names = [
    ...tokenNames("text").map((name) => `text-${name}`),
    ...tokenNames("radius").map((name) => `rounded-${name}`),
    ...tokenNames("shadow").map((name) => `shadow-${name}`),
  ];
  const missing = names.filter((name) => !screen.queryByText(name));
  expect(missing).toEqual([]);
});

test("the sheet shows no token that was removed from tokens.css", () => {
  const colours = colourGroups.flatMap(({ names }) => names);
  expect(colours.toSorted()).toEqual(tokenNames("color").toSorted());
  expect(textClasses).toHaveLength(tokenNames("text").length);
  expect(radiusClasses).toHaveLength(tokenNames("radius").length);
  expect(shadowNames).toHaveLength(tokenNames("shadow").length);
});

test("colours are shown as hex values", () => {
  expect(toHex("rgb(44, 45, 91)")).toBe("#2C2D5B");
  expect(toHex("rgba(229, 229, 229, 0.4)")).toBe("#E5E5E5 40%");
  expect(toHex("color(srgb 0.172549 0.176471 0.356863 / 0.06)")).toBe("#2C2D5B 6%");
});
