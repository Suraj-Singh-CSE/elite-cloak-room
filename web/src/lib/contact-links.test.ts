import { expect, test } from "vitest";
import { emailLink, phoneLink, toContactDetail, whatsappLink } from "./contact-links";

test("an unknown number shows the design's placeholder and has no link", () => {
  const phone = toContactDetail(null, true);
  expect(phone.text).toBe("+91 XXXXX XXXXX");
  expect(phoneLink(phone)).toBeUndefined();
  expect(whatsappLink(phone)).toBeUndefined();
});

test("an unconfirmed value is shown without a link", () => {
  const email = toContactDetail("sample@example.com", false);
  expect(email.text).toBe("sample@example.com");
  expect(emailLink(email)).toBeUndefined();
  expect(phoneLink(toContactDetail("+91 00000 00000", false))).toBeUndefined();
});

test("a confirmed value becomes a link", () => {
  expect(emailLink(toContactDetail("sample@example.com", true))).toBe("mailto:sample@example.com");
  expect(phoneLink(toContactDetail("+91 00000 00000", true))).toBe("tel:+910000000000");
});
