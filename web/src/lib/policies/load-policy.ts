import { readFileSync } from "node:fs";
import path from "node:path";
import { settings } from "@elite-cloak-room/config";
import { parseFrontmatter, parseMarkdown, type MarkdownBlock } from "./markdown";
import { fillPlaceholders } from "./placeholders";
import { isPolicySlug, type PolicySlug } from "./policy-list";

/*
 * Reads a policy from src/content/policies. The pages are built ahead of time, so this runs during
 * the build and in tests, never in the browser. Import it in server components only.
 */

export type Policy = {
  slug: PolicySlug;
  title: string;
  /** A date written as "2027-01-15" is shown as "15 January 2027"; any other text as it is. */
  lastUpdated: string;
  /** The "In short" box, also used as the description for search engines. */
  summary: string;
  /** The red note shown while the text is still a draft. Leave it out to hide the note. */
  draftNote?: string;
  blocks: MarkdownBlock[];
};

const requiredFields = ["title", "slug", "lastUpdated", "summary"] as const;
const knownFields = new Set<string>([...requiredFields, "draftNote"]);

/** Next.js runs from the web folder, both when building and in tests. */
export const policiesDirectory = path.join(process.cwd(), "src", "content", "policies");

export function loadPolicy(slug: PolicySlug, directory: string = policiesDirectory): Policy {
  // Only known names, so a file name can never point outside the folder.
  if (!isPolicySlug(slug)) {
    throw new Error(`"${slug}" is not a policy`);
  }
  const file = path.join(directory, `${slug}.md`);

  let source: string;
  try {
    source = readFileSync(file, "utf8");
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === "ENOENT") {
      throw new Error(`The policy file ${slug}.md is missing from ${directory}`);
    }
    throw error;
  }

  try {
    return parsePolicy(slug, fillPlaceholders(source, settings));
  } catch (error) {
    throw new Error(`${slug}.md: ${(error as Error).message}`);
  }
}

export function parsePolicy(slug: PolicySlug, source: string): Policy {
  const { data, body } = parseFrontmatter(source);

  for (const key of Object.keys(data)) {
    if (!knownFields.has(key)) {
      throw new Error(`Unknown frontmatter field "${key}"`);
    }
  }
  for (const key of requiredFields) {
    if (!data[key]) {
      throw new Error(`The frontmatter needs "${key}"`);
    }
  }
  if (data.slug !== slug) {
    throw new Error(`The slug in the frontmatter is "${data.slug}", but the file is "${slug}.md"`);
  }

  return {
    slug,
    title: data.title!,
    lastUpdated: formatLastUpdated(data.lastUpdated!),
    summary: data.summary!,
    draftNote: data.draftNote || undefined,
    blocks: parseMarkdown(body),
  };
}

const dateFormat = new Intl.DateTimeFormat("en-IN", {
  day: "numeric",
  month: "long",
  year: "numeric",
  timeZone: "UTC",
});

function formatLastUpdated(value: string): string {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    return value;
  }
  const date = new Date(`${value}T00:00:00Z`);
  if (Number.isNaN(date.getTime()) || date.toISOString().slice(0, 10) !== value) {
    throw new Error(`"${value}" is not a real date`);
  }
  return dateFormat.format(date);
}
