import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative } from "node:path";
import { NextRequest } from "next/server";
import { expect, test } from "vitest";
import { proxy } from "@/proxy";

/*
 * Part 2.9: the Content Security Policy allows only scripts with the nonce of the response, so the
 * code of the website must not need an inline script or an inline event handler, and every login
 * page gets the policy with a fresh nonce.
 */

const SOURCE = join(__dirname, "..");

function sourceFiles(folder: string): string[] {
  return readdirSync(folder).flatMap((name) => {
    const path = join(folder, name);
    if (statSync(path).isDirectory()) return sourceFiles(path);
    return /\.(ts|tsx)$/.test(name) && !/\.test\.tsx?$/.test(name) ? [path] : [];
  });
}

test.each([
  "/login",
  "/sign-up",
  "/forgot-password",
  "/account/password",
  "/welcome",
  "/book",
  "/book/3f2b8c1e-0000-4000-8000-00000000b001/2",
])(
  "%s gets the policy with a nonce for scripts",
  (path) => {
    const response = proxy(new NextRequest(`http://localhost:3000${path}`));
    const policy = response.headers.get("content-security-policy") ?? "";
    expect(policy).toMatch(/script-src 'self' 'nonce-[A-Za-z0-9+/]{22}==' 'strict-dynamic'/);
    const scripts = policy.split(";").find((part) => part.trim().startsWith("script-src")) ?? "";
    expect(scripts).not.toContain("unsafe-inline");
    expect(scripts).not.toContain("unsafe-eval");
    expect(policy).toContain("object-src 'none'");
    expect(policy).toContain("base-uri 'self'");
    expect(policy).toContain("form-action 'self'");
  },
);

test("the code has no inline script, inline event handler or javascript: address", () => {
  const found: string[] = [];
  for (const file of sourceFiles(SOURCE)) {
    const name = relative(SOURCE, file);
    const text = readFileSync(file, "utf8")
      // Comments may describe what is refused.
      .replace(/\/\*[\s\S]*?\*\//g, "")
      .replace(/^\s*\/\/.*$/gm, "");
    const checks: [string, RegExp][] = [
      ["dangerouslySetInnerHTML", /dangerouslySetInnerHTML/],
      ["an inline script element", /<script[\s>]/i],
      ["next/script", /from\s+["']next\/script["']/],
      ["an inline event handler in HTML", /\son[a-z]+\s*=\s*["'`]/i],
      ["a javascript: address", /["'`]javascript:/i],
      ["eval or new Function", /\beval\(|new Function\(/],
      ["innerHTML or outerHTML", /\.(inner|outer)HTML\s*=/],
      ["document.write", /document\.write/],
    ];
    for (const [what, pattern] of checks) {
      if (pattern.test(text)) found.push(`${name}: ${what}`);
    }
  }
  expect(found).toEqual([]);
});
