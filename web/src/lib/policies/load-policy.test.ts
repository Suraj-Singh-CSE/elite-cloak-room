import { mkdtempSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { formatRupees, settings } from "@elite-cloak-room/config";
import { describe, expect, test } from "vitest";
import { loadPolicy, parsePolicy, policiesDirectory } from "./load-policy";
import { fillPlaceholders } from "./placeholders";
import { policies, type PolicySlug } from "./policy-list";

const frontmatter = (fields: string) => `---\n${fields}\n---\n`;
const validFields = 'title: Terms of Use\nslug: terms\nlastUpdated: "[date]"\nsummary: Short.';

describe("the policy files", () => {
  test.each(policies.map((policy) => [policy.slug, policy] as const))(
    "%s loads, and its title matches the menu",
    (slug, { label }) => {
      const policy = loadPolicy(slug);
      expect(policy.title).toBe(label);
      expect(policy.blocks.length).toBeGreaterThan(0);
    },
  );

  test("there is a file for each policy and no other", () => {
    const files = readdirSync(policiesDirectory).filter((file) => file.endsWith(".md"));
    expect(files.sort()).toEqual(policies.map(({ slug }) => `${slug}.md`).sort());
  });

  test("prices come from packages/config, not from the text", () => {
    for (const { slug } of policies) {
      const source = readFileSync(path.join(policiesDirectory, `${slug}.md`), "utf8");
      expect(source, `${slug}.md has a typed price`).not.toMatch(/₹\s*\d/);
    }
    const terms = JSON.stringify(loadPolicy("terms").blocks);
    expect(terms).toContain(`${formatRupees(settings.storage.extraWeekPaise)}/week`);
  });
});

describe("parsePolicy", () => {
  test("reads the frontmatter", () => {
    const policy = parsePolicy("terms", `${frontmatter(validFields)}\n## 1. One\n\nText.`);
    expect(policy).toMatchObject({
      slug: "terms",
      title: "Terms of Use",
      lastUpdated: "[date]",
      summary: "Short.",
      draftNote: undefined,
    });
  });

  test("shows a date in Indian English", () => {
    const fields = validFields.replace('"[date]"', "2027-01-15");
    expect(parsePolicy("terms", frontmatter(fields)).lastUpdated).toBe("15 January 2027");
    expect(() =>
      parsePolicy("terms", frontmatter(validFields.replace('"[date]"', "2027-02-30"))),
    ).toThrow(/real date/);
  });

  test.each([
    ["a missing field", validFields.replace("summary: Short.", "")],
    ["an unknown field", `${validFields}\nauthor: Someone`],
    ["a slug that does not match the file", validFields.replace("slug: terms", "slug: privacy")],
  ])("stops on %s", (_name, fields) => {
    expect(() => parsePolicy("terms", frontmatter(fields))).toThrow();
  });
});

describe("loadPolicy", () => {
  test("says which file is missing", () => {
    const empty = mkdtempSync(path.join(tmpdir(), "policies-"));
    expect(() => loadPolicy("privacy", empty)).toThrow(/privacy\.md is missing/);
  });

  test("names the file when its content is wrong", () => {
    const directory = mkdtempSync(path.join(tmpdir(), "policies-"));
    writeFileSync(path.join(directory, "terms.md"), "no frontmatter");
    expect(() => loadPolicy("terms", directory)).toThrow(/^terms\.md: /);
  });

  test("refuses a name that is not a policy, such as a path", () => {
    expect(() => loadPolicy("../secrets" as PolicySlug)).toThrow(/not a policy/);
  });
});

describe("fillPlaceholders", () => {
  const sample = {
    storage: { extraWeekPaise: 14900, maxExtraWeeks: 16 },
    fee: { latePaise: null },
  };

  test("fills in a price", () => {
    expect(fillPlaceholders("Charged at {{ storage.extraWeekPaise }}/week.", sample)).toBe(
      "Charged at ₹149/week.",
    );
  });

  test.each([
    ["a setting that is not a price", "{{storage.maxExtraWeeks}}", /not a price/],
    ["a price that does not exist", "{{storage.otherPaise}}", /not in packages/],
    ["a price without a value yet", "{{fee.latePaise}}", /no value yet/],
    ["an inherited property", "{{constructorPaise}}", /not in packages/],
    ["a strange path", "{{storage..extraWeekPaise}}", /not a price/],
  ])("stops on %s", (_name, text, message) => {
    expect(() => fillPlaceholders(text, sample)).toThrow(message);
  });
});
