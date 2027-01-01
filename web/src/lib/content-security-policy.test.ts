import { expect, test } from "vitest";
import { contentSecurityPolicy, createNonce } from "./content-security-policy";

/** The policy as a map from directive to its values. */
function parse(policy: string): Map<string, string[]> {
  return new Map(
    policy.split("; ").map((directive) => {
      const [name, ...values] = directive.split(" ");
      return [name!, values];
    }),
  );
}

const apiOrigin = "https://api.elitecloakroom.com";

test("the production policy allows only this site's scripts with the nonce", () => {
  const policy = contentSecurityPolicy({ nonce: "abc123", isDevelopment: false, apiOrigin });
  expect(policy).toBe(
    [
      "default-src 'self'",
      "script-src 'self' 'nonce-abc123' 'strict-dynamic'",
      "style-src 'self' 'nonce-abc123'",
      "style-src-attr 'unsafe-inline'",
      "img-src 'self' data:",
      "font-src 'self'",
      "connect-src 'self' https://api.elitecloakroom.com",
      "object-src 'none'",
      "base-uri 'self'",
      "form-action 'self'",
      "frame-ancestors 'none'",
      "upgrade-insecure-requests",
    ].join("; "),
  );
});

test("production never allows inline scripts, eval or other websites, except fetch to the API", () => {
  const directives = parse(contentSecurityPolicy({ nonce: "n", isDevelopment: false, apiOrigin }));
  for (const [name, values] of directives) {
    expect(values, name).not.toContain("'unsafe-eval'");
    expect(
      values.filter((value) => /^(https?:|\*|ws:)/.test(value)),
      name,
    ).toEqual(name === "connect-src" ? [apiOrigin] : []);
    if (name !== "style-src-attr") expect(values, name).not.toContain("'unsafe-inline'");
  }
});

test("development adds only what next dev needs", () => {
  const directives = parse(
    contentSecurityPolicy({ nonce: "n", isDevelopment: true, apiOrigin: "http://localhost:8080" }),
  );
  expect(directives.get("script-src")).toEqual([
    "'self'",
    "'nonce-n'",
    "'strict-dynamic'",
    "'unsafe-eval'",
  ]);
  expect(directives.get("style-src")).toEqual(["'self'", "'unsafe-inline'"]);
  expect(directives.get("connect-src")).toEqual(["'self'", "http://localhost:8080", "ws:"]);
  expect(directives.has("upgrade-insecure-requests")).toBe(false);
  expect(directives.get("frame-ancestors")).toEqual(["'none'"]);
});

test("a nonce is 128 random bits in Base64 and never repeats", () => {
  const nonces = Array.from({ length: 50 }, createNonce);
  for (const nonce of nonces) expect(nonce).toMatch(/^[A-Za-z0-9+/]{22}==$/);
  expect(new Set(nonces).size).toBe(nonces.length);
});

test("connect-src names exactly the API origin, never a path or a wildcard", () => {
  const directives = parse(
    contentSecurityPolicy({
      nonce: "n",
      isDevelopment: false,
      apiOrigin: "https://api.example.in",
    }),
  );
  expect(directives.get("connect-src")).toEqual(["'self'", "https://api.example.in"]);
  expect(directives.get("script-src")).not.toContain("https://api.example.in");
  expect(directives.get("default-src")).toEqual(["'self'"]);
});
