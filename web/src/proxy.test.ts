import { NextRequest } from "next/server";
import { expect, test } from "vitest";
import { proxy } from "./proxy";

const nonceOf = (policy: string | null) => policy?.match(/'nonce-([^']+)'/)?.[1];

test("every page gets the policy, with the same nonce for Next.js and the browser", () => {
  const response = proxy(new NextRequest("http://localhost:3000/pricing"));
  const policy = response.headers.get("content-security-policy");
  expect(policy).toMatch(/^default-src 'self'; script-src 'self' 'nonce-[^']+' 'strict-dynamic'/);
  expect(policy).toContain("frame-ancestors 'none'");
  // Next.js reads the request's copy while it renders the page and puts the nonce on its scripts.
  expect(response.headers.get("x-middleware-request-content-security-policy")).toBe(policy);
});

test("each response has a new nonce", () => {
  const first = proxy(new NextRequest("http://localhost:3000/"));
  const second = proxy(new NextRequest("http://localhost:3000/"));
  const firstNonce = nonceOf(first.headers.get("content-security-policy"));
  expect(firstNonce).toBeTruthy();
  expect(firstNonce).not.toBe(nonceOf(second.headers.get("content-security-policy")));
});

test("the tests run the production policy", () => {
  const policy = proxy(new NextRequest("http://localhost:3000/")).headers.get(
    "content-security-policy",
  );
  expect(policy).not.toContain("unsafe-eval");
  expect(policy).toContain("upgrade-insecure-requests");
});

test("the policy lets pages call the API of NEXT_PUBLIC_API_URL (default: localhost:8080)", () => {
  const policy = proxy(new NextRequest("http://localhost:3000/")).headers.get(
    "content-security-policy",
  );
  expect(policy).toContain("connect-src 'self' http://localhost:8080;");
});
