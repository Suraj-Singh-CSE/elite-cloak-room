import { expect, test } from "vitest";
import { localApiUrl, parseApiUrl } from "./api-url";

test("without a value, the local backend is used", () => {
  expect(parseApiUrl(undefined)).toBe(localApiUrl);
  expect(parseApiUrl("  ")).toBe("http://localhost:8080");
});

test.each([
  ["https://api.elitecloakroom.com", "https://api.elitecloakroom.com"],
  ["https://api.elitecloakroom.com/", "https://api.elitecloakroom.com"],
  ["http://localhost:8081", "http://localhost:8081"],
  ["  https://API.Example.in:8443  ", "https://api.example.in:8443"],
])("%s gives the origin %s", (value, origin) => {
  expect(parseApiUrl(value)).toBe(origin);
});

test.each([
  "api.elitecloakroom.com",
  "ftp://api.example.in",
  "javascript:alert(1)",
  "https://api.example.in/api",
  "https://api.example.in/api/v1/",
  "https://api.example.in?x=1",
  "https://api.example.in/?",
  "https://api.example.in#top",
  "https://user:pass@api.example.in",
])("%s is refused", (value) => {
  expect(() => parseApiUrl(value)).toThrow(/NEXT_PUBLIC_API_URL/);
});

test("a production build needs https, except for an API on this computer", () => {
  expect(() => parseApiUrl("http://api.example.in", { production: true })).toThrow(/https/);
  expect(parseApiUrl("https://api.example.in", { production: true })).toBe(
    "https://api.example.in",
  );
  expect(parseApiUrl("http://localhost:8080", { production: true })).toBe("http://localhost:8080");
  expect(parseApiUrl("http://127.0.0.1:8080", { production: true })).toBe("http://127.0.0.1:8080");
});
