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

test("the production policy allows only this site's scripts with the nonce, and Razorpay's checkout", () => {
  const policy = contentSecurityPolicy({ nonce: "abc123", isDevelopment: false, apiOrigin });
  expect(policy).toBe(
    [
      "default-src 'self'",
      "script-src 'self' 'nonce-abc123' 'strict-dynamic' https://checkout.razorpay.com",
      "style-src 'self' 'nonce-abc123'",
      "style-src-attr 'unsafe-inline'",
      "img-src 'self' data:",
      "font-src 'self'",
      "connect-src 'self' https://api.elitecloakroom.com",
      "frame-src 'self' https://api.razorpay.com https://checkout.razorpay.com",
      "object-src 'none'",
      "base-uri 'self'",
      "form-action 'self'",
      "frame-ancestors 'none'",
      "upgrade-insecure-requests",
    ].join("; "),
  );
});

/** The only other websites of the policy: the API (fetch) and Razorpay's checkout (part 3.7). */
const otherWebsites: Record<string, string[]> = {
  "connect-src": [apiOrigin],
  "script-src": ["https://checkout.razorpay.com"],
  "frame-src": ["https://api.razorpay.com", "https://checkout.razorpay.com"],
};

test("production never allows inline scripts, eval or other websites, except the API and Razorpay", () => {
  const directives = parse(contentSecurityPolicy({ nonce: "n", isDevelopment: false, apiOrigin }));
  for (const [name, values] of directives) {
    expect(values, name).not.toContain("'unsafe-eval'");
    expect(
      values.filter((value) => /^(https?:|\*|ws:)/.test(value)),
      name,
    ).toEqual(otherWebsites[name] ?? []);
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
    "https://checkout.razorpay.com",
    "'unsafe-eval'",
  ]);
  expect(directives.get("frame-src")).toEqual([
    "'self'",
    "https://api.razorpay.com",
    "https://checkout.razorpay.com",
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

test("Razorpay: exact origins over https, no wildcard, and the nonce and 'strict-dynamic' stay", () => {
  for (const isDevelopment of [false, true]) {
    const directives = parse(contentSecurityPolicy({ nonce: "n0", isDevelopment, apiOrigin }));
    const scripts = directives.get("script-src") ?? [];
    expect(scripts.slice(0, 3)).toEqual(["'self'", "'nonce-n0'", "'strict-dynamic'"]);
    expect(scripts.filter((value) => value.includes("razorpay"))).toEqual([
      "https://checkout.razorpay.com",
    ]);
    for (const values of directives.values()) {
      for (const value of values) expect(value).not.toMatch(/\*|^https?:$|^http:\/\//);
    }
    // Razorpay needs nothing in these from the page itself: its calls and images are in its iframe.
    expect(directives.get("connect-src")?.join(" ")).not.toContain("razorpay");
    expect(directives.get("img-src")).toEqual(["'self'", "data:"]);
    expect(directives.get("form-action")).toEqual(["'self'"]);
  }
});
