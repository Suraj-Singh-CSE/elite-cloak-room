/*
 * A small Markdown reader for the policy pages. It understands only what the policies use:
 *
 * - frontmatter between two "---" lines, one `key: value` per line
 * - "## " and "### " headings (the page already has its <h1> and the article title)
 * - paragraphs, "- " lists and "1. " lists
 * - **bold** and [links](/address)
 *
 * It returns data, not HTML. React writes that data as text, so HTML in a policy file, such as
 * <script>, is shown as plain characters and never becomes an element. Anything else it does not
 * understand stays plain text too.
 */

export type MarkdownInline =
  | { type: "text"; value: string }
  | { type: "strong"; children: MarkdownInline[] }
  | { type: "link"; href: string; children: MarkdownInline[] };

export type MarkdownBlock =
  | { type: "heading"; level: 2 | 3; children: MarkdownInline[] }
  | { type: "paragraph"; children: MarkdownInline[] }
  | { type: "list"; ordered: boolean; items: MarkdownInline[][] };

export type Frontmatter = Record<string, string>;

const keyPattern = /^[a-zA-Z][a-zA-Z0-9]*$/;

/** Splits a file into its frontmatter and its Markdown body. */
export function parseFrontmatter(source: string): { data: Frontmatter; body: string } {
  const lines = source
    .replace(/^\uFEFF/, "")
    .replace(/\r\n?/g, "\n")
    .split("\n");
  if (lines[0] !== "---") {
    throw new Error('The file must start with a "---" line, followed by its frontmatter');
  }
  const end = lines.indexOf("---", 1);
  if (end === -1) {
    throw new Error('The frontmatter has no closing "---" line');
  }

  // An object without a prototype, so a key such as "__proto__" stays an ordinary key.
  const data: Frontmatter = Object.create(null);
  for (const [index, line] of lines.slice(1, end).entries()) {
    if (line.trim() === "") continue;
    const colon = line.indexOf(":");
    const key = colon === -1 ? "" : line.slice(0, colon).trim();
    if (!keyPattern.test(key)) {
      throw new Error(`Frontmatter line ${index + 2} must look like "key: value", not "${line}"`);
    }
    if (key in data) {
      throw new Error(`The frontmatter has "${key}" twice`);
    }
    data[key] = unquote(line.slice(colon + 1).trim());
  }

  return { data, body: lines.slice(end + 1).join("\n") };
}

function unquote(value: string): string {
  const first = value[0];
  if (value.length >= 2 && (first === '"' || first === "'") && value.endsWith(first)) {
    return value.slice(1, -1);
  }
  return value;
}

const unorderedItem = /^[-*] +(.*)$/;
const orderedItem = /^\d+\. +(.*)$/;

/** Reads the Markdown body into blocks. */
export function parseMarkdown(body: string): MarkdownBlock[] {
  const blocks: MarkdownBlock[] = [];
  let paragraph: string[] = [];
  let list: { ordered: boolean; items: string[] } | null = null;

  const flush = () => {
    if (paragraph.length > 0) {
      blocks.push({ type: "paragraph", children: parseInline(paragraph.join(" ")) });
      paragraph = [];
    }
    if (list) {
      blocks.push({ type: "list", ordered: list.ordered, items: list.items.map(parseInline) });
      list = null;
    }
  };

  for (const rawLine of body.replace(/\r\n?/g, "\n").split("\n")) {
    const line = rawLine.trim();
    if (line === "") {
      flush();
      continue;
    }

    const heading = /^(#{1,6}) +(.*)$/.exec(line);
    if (heading) {
      const level = heading[1]!.length;
      if (level !== 2 && level !== 3) {
        throw new Error(`Use "## " or "### " for headings, not "${heading[1]} ": "${line}"`);
      }
      flush();
      blocks.push({ type: "heading", level, children: parseInline(heading[2]!) });
      continue;
    }

    const unordered = unorderedItem.exec(line);
    const ordered = unordered ? null : orderedItem.exec(line);
    const item = unordered ?? ordered;
    if (item && paragraph.length === 0) {
      const isOrdered = Boolean(ordered);
      if (list && list.ordered !== isOrdered) flush();
      list ??= { ordered: isOrdered, items: [] };
      list.items.push(item[1]!);
      continue;
    }

    if (list) {
      // A line under a list item continues that item.
      list.items[list.items.length - 1] += ` ${line}`;
    } else {
      paragraph.push(line);
    }
  }
  flush();

  return blocks;
}

/** Reads **bold**, [links](/address) and backslash escapes such as \*. */
export function parseInline(text: string): MarkdownInline[] {
  const nodes: MarkdownInline[] = [];
  let plain = "";
  let index = 0;

  const pushText = () => {
    if (plain) nodes.push({ type: "text", value: plain });
    plain = "";
  };

  while (index < text.length) {
    const char = text[index]!;

    if (char === "\\" && index + 1 < text.length && /[\\*[\]()]/.test(text[index + 1]!)) {
      plain += text[index + 1];
      index += 2;
      continue;
    }

    if (text.startsWith("**", index)) {
      const close = text.indexOf("**", index + 2);
      if (close > index + 2) {
        pushText();
        nodes.push({ type: "strong", children: parseInline(text.slice(index + 2, close)) });
        index = close + 2;
        continue;
      }
    }

    if (char === "[") {
      const link = /^\[([^\]]+)\]\(([^()\s]+)\)/.exec(text.slice(index));
      if (link) {
        pushText();
        nodes.push({
          type: "link",
          href: checkHref(link[2]!),
          children: parseInline(link[1]!),
        });
        index += link[0].length;
        continue;
      }
    }

    plain += char;
    index += 1;
  }
  pushText();

  return nodes;
}

/**
 * Links may go to a page of this site ("/support"), to another website over HTTPS, or to an email
 * address. Anything else, such as "javascript:", stops the build.
 */
function checkHref(href: string): string {
  const isPage = href.startsWith("/") && !href.startsWith("//") && !href.includes("\\");
  if (isPage || /^https:\/\/[^/]/.test(href) || /^mailto:[^@\s]+@[^@\s]+$/.test(href)) {
    return href;
  }
  throw new Error(`Links must start with "/", "https://" or "mailto:", not "${href}"`);
}
