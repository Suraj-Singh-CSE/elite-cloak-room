import { expect, test } from "vitest";
import { localSiteUrl, parseSiteUrl } from "./site-url";

test("falls back to the local address when SITE_URL is not set", () => {
  expect(parseSiteUrl(undefined).href).toBe(`${localSiteUrl}/`);
  expect(parseSiteUrl("  ").href).toBe(`${localSiteUrl}/`);
});

test("accepts the website's address, with or without a slash at the end", () => {
  expect(parseSiteUrl("https://elitecloakroom.com").origin).toBe("https://elitecloakroom.com");
  expect(parseSiteUrl("https://elitecloakroom.com/").origin).toBe("https://elitecloakroom.com");
});

test("refuses anything that is not only the address of a website", () => {
  expect(() => parseSiteUrl("elitecloakroom.com")).toThrow(/full address/);
  expect(() => parseSiteUrl("ftp://elitecloakroom.com")).toThrow(/https:\/\//);
  expect(() => parseSiteUrl("javascript:alert(1)")).toThrow(/https:\/\//);
  expect(() => parseSiteUrl("https://elitecloakroom.com/en")).toThrow(/only the address/);
  expect(() => parseSiteUrl("https://elitecloakroom.com/?a=1")).toThrow(/only the address/);
  expect(() => parseSiteUrl("https://user:pass@elitecloakroom.com")).toThrow(/only the address/);
});
