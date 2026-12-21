import { expect, test } from "vitest";
import { firstName, initials } from "./names";

test.each([
  ["Rahul Sharma", "Rahul", "RS"],
  ["Rahul Kumar Sharma", "Rahul", "RS"],
  ["  rahul   sharma ", "rahul", "RS"],
  ["Rahul", "Rahul", "R"],
  ["राहुल शर्मा", "राहुल", "राश"],
  ["Élodie Ångström", "Élodie", "ÉÅ"],
  ["   ", "", ""],
])("%j gives first name %j and initials %j", (name, first, letters) => {
  expect(firstName(name)).toBe(first);
  expect(initials(name)).toBe(letters);
});
