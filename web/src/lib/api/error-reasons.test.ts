import { readFileSync } from "node:fs";
import { expect, test } from "vitest";
import { passwordProblemMessages, reasonMessages } from "@/content/auth-errors";
import { errorReasons, passwordProblemReasons } from "./error-reasons";

/** Tests run in web/, so the repository root is one folder up. */
const repoFile = (path: string) => readFileSync(`../${path}`, "utf8");

/** The `reason` column of the "Error reasons" table in backend/README.md. */
function readmeReasons(): string[] {
  const readme = repoFile("backend/README.md");
  const section = readme.split("## Error reasons")[1]?.split("\n## ")[0] ?? "";
  return [...section.matchAll(/^\| `([a-z-]+)` \|/gm)]
    .map((match) => match[1]!)
    .filter((key) => key !== "reason"); // the header row
}

/** The keys of backend/src/main/java/com/elitecloakroom/api/web/ErrorReason.java. */
function javaReasons(): string[] {
  const java = repoFile("backend/src/main/java/com/elitecloakroom/api/web/ErrorReason.java");
  return [...java.matchAll(/^\s{4}([A-Z][A-Z_]*)\(/gm)].map((match) =>
    match[1]!.toLowerCase().replaceAll("_", "-"),
  );
}

/** The constants of PasswordPolicy.Problem, in kebab-case as the API sends them. */
function javaPasswordProblems(): string[] {
  const java = repoFile(
    "backend/src/main/java/com/elitecloakroom/api/security/PasswordPolicy.java",
  );
  const body = java.split("enum Problem")[1]?.split(";")[0] ?? "";
  return [...body.matchAll(/([A-Z][A-Z_]*)\(/g)].map((match) =>
    match[1]!.toLowerCase().replaceAll("_", "-"),
  );
}

test("the backend README table and the website list the same reasons", () => {
  const fromReadme = readmeReasons();
  expect(fromReadme.length).toBeGreaterThan(10);
  expect([...fromReadme].sort()).toEqual([...errorReasons].sort());
});

test("ErrorReason.java and the website list the same reasons", () => {
  const fromJava = javaReasons();
  expect(fromJava.length).toBeGreaterThan(10);
  expect([...fromJava].sort()).toEqual([...errorReasons].sort());
});

test("every reason has a short message", () => {
  for (const reason of errorReasons) {
    const message = reasonMessages[reason];
    expect(message, reason).toBeTruthy();
    expect(message.length, reason).toBeLessThanOrEqual(120);
  }
  expect(Object.keys(reasonMessages).sort()).toEqual([...errorReasons].sort());
});

test("every password rule problem of the backend has a message", () => {
  expect([...javaPasswordProblems()].sort()).toEqual([...passwordProblemReasons].sort());
  expect(Object.keys(passwordProblemMessages).sort()).toEqual([...passwordProblemReasons].sort());
});

test("messages never reveal whether an account exists", () => {
  for (const reason of ["wrong-credentials", "code-not-accepted"] as const) {
    expect(reasonMessages[reason]).not.toMatch(
      /no account|not registered|doesn't exist|not found/i,
    );
  }
});
