import { expect, test } from "vitest";
import { isCurrentPage } from "./routes";

test.each([
  ["/", "/", true],
  ["/pricing", "/", false],
  ["/pricing", "/pricing", true],
  ["/pricing/group", "/pricing", true],
  ["/pricing-old", "/pricing", false],
])("on %s, the link to %s is current: %s", (pathname, href, expected) => {
  expect(isCurrentPage(pathname, href)).toBe(expected);
});
