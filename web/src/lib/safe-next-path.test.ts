import { expect, test } from "vitest";
import {
  defaultNextPath,
  loginHref,
  loginLink,
  safeNextPath,
  signUpHref,
  withNextPath,
} from "./safe-next-path";

test.each([
  ["/book", "/book"],
  ["/dashboard", "/dashboard"],
  ["/dashboard/bookings?tab=past", "/dashboard/bookings?tab=past"],
  ["/book?plan=basic&step=2", "/book?plan=basic&step=2"],
  ["/pricing#faq", "/pricing#faq"],
  ["/book/../dashboard", "/dashboard"],
  ["/a/%2e%2e/book", "/book"],
  ["/book%20now", "/book%20now"],
])("%s is accepted as %s", (value, expected) => {
  expect(safeNextPath(value)).toBe(expected);
});

test.each([
  // Other websites
  ["//evil.com"],
  ["///evil.com"],
  ["/\\evil.com"],
  ["\\\\evil.com"],
  ["/\\/evil.com"],
  ["https://evil.com"],
  ["http:evil.com"],
  ["javascript:alert(1)"],
  ["JaVaScRiPt:alert(1)"],
  ["data:text/html,<script>alert(1)</script>"],
  ["evil.com"],
  ["book"],
  ["./book"],
  ["../book"],
  ["?next=//evil.com"],
  ["#//evil.com"],
  // Encoded tricks
  ["/%2F%2Fevil.com"],
  ["/%2f/evil.com"],
  ["%2F%2Fevil.com"],
  ["/%5Cevil.com"],
  ["/%5C%5Cevil.com"],
  ["/%252F%252Fevil.com"],
  ["/%25252F%25252Fevil.com"],
  ["/%2525252F%2525252Fevil.com"],
  ["/%09/evil.com"],
  ["/%0d%0aLocation:%20https://evil.com"],
  ["/%00"],
  ["/%E0%A4%A"],
  ["/%"],
  // Control characters, spaces and look-alikes
  ["/\t/evil.com"],
  ["/\n/evil.com"],
  ["/\r/evil.com"],
  ["/\u0000"],
  ["/\u007f"],
  [" /book"],
  ["/book "],
  ["/／evil.com"],
  ["/\u2215\u2215evil.com"],
  ["/bооk"], // Cyrillic "о"
  // Empty, too long, not a string
  [""],
  ["/" + "a".repeat(512)],
  [undefined],
  [null],
  [42],
  [["/book"]],
  // Login pages would loop
  ["/login"],
  ["/login?next=/book"],
  ["/sign-up"],
  ["/forgot-password"],
  ["/%6Cogin"],
])("%j is refused", (value) => {
  expect(safeNextPath(value)).toBe("/");
});

test("the default is the home page until the dashboard exists", () => {
  expect(defaultNextPath).toBe("/");
  expect(safeNextPath(undefined)).toBe("/");
});

test("the fallback can be chosen", () => {
  expect(safeNextPath("//evil.com", "/pricing")).toBe("/pricing");
  expect(safeNextPath(undefined, "/book")).toBe("/book");
});

test("exactly 512 characters are still accepted", () => {
  const value = "/" + "a".repeat(511);
  expect(safeNextPath(value)).toBe(value);
});

test("loginHref encodes next and keeps slashes readable", () => {
  expect(loginHref("/book")).toBe("/login?next=/book");
  expect(loginHref("/dashboard/bookings?tab=past&x=1")).toBe(
    "/login?next=/dashboard/bookings%3Ftab%3Dpast%26x%3D1",
  );
  expect(loginHref("//evil.com")).toBe("/login");
  // Reading it back gives the same path.
  const next = new URL(loginHref("/book?plan=basic"), "https://x.test").searchParams.get("next");
  expect(safeNextPath(next)).toBe("/book?plan=basic");
});

test("links between the account pages keep a safe next and drop a refused one", () => {
  expect(loginLink()).toBe("/login");
  expect(loginLink("/book")).toBe("/login?next=/book");
  expect(signUpHref("/book?plan=basic")).toBe("/sign-up?next=/book%3Fplan%3Dbasic");
  expect(signUpHref("//evil.example")).toBe("/sign-up");
  expect(loginLink("https://evil.example/book")).toBe("/login");
  expect(withNextPath("/welcome", "/sign-up")).toBe("/welcome");
  expect(withNextPath("/welcome", undefined)).toBe("/welcome");
});
