import { describe, expect, test } from "vitest";
import { parseFrontmatter, parseInline, parseMarkdown } from "./markdown";

describe("parseFrontmatter", () => {
  test("reads keys and values, with or without quotes", () => {
    const { data, body } = parseFrontmatter(
      "---\ntitle: Terms of Use\nlastUpdated: \"[date]\"\nnote: 'a: b'\n---\n\n## One\n",
    );
    expect({ ...data }).toEqual({ title: "Terms of Use", lastUpdated: "[date]", note: "a: b" });
    expect(body).toBe("\n## One\n");
  });

  test("accepts Windows line endings", () => {
    expect(parseFrontmatter("---\r\ntitle: A\r\n---\r\nText").data.title).toBe("A");
  });

  test.each([
    ["no frontmatter", "## Title"],
    ["no closing line", "---\ntitle: A\n"],
    ["a line without a key", "---\njust text\n---\n"],
    ["a key twice", "---\ntitle: A\ntitle: B\n---\n"],
  ])("stops on %s", (_name, source) => {
    expect(() => parseFrontmatter(source)).toThrow();
  });

  test('refuses keys that are not plain names, such as "__proto__"', () => {
    expect(() => parseFrontmatter("---\n__proto__: x\n---\n")).toThrow(/key: value/);
  });
});

describe("parseMarkdown", () => {
  test("reads headings, paragraphs and lists", () => {
    const blocks = parseMarkdown(
      "## 1. About\n\nFirst line\nsecond line.\n\n- one\n- two\n\n1. first\n2. second\n\n### Detail",
    );
    expect(blocks).toEqual([
      { type: "heading", level: 2, children: [{ type: "text", value: "1. About" }] },
      { type: "paragraph", children: [{ type: "text", value: "First line second line." }] },
      {
        type: "list",
        ordered: false,
        items: [[{ type: "text", value: "one" }], [{ type: "text", value: "two" }]],
      },
      {
        type: "list",
        ordered: true,
        items: [[{ type: "text", value: "first" }], [{ type: "text", value: "second" }]],
      },
      { type: "heading", level: 3, children: [{ type: "text", value: "Detail" }] },
    ]);
  });

  test("refuses a first-level heading, because the page has its own", () => {
    expect(() => parseMarkdown("# Title")).toThrow(/"## "/);
  });

  test("keeps HTML as text", () => {
    expect(parseMarkdown('<script>alert("x")</script>')).toEqual([
      { type: "paragraph", children: [{ type: "text", value: '<script>alert("x")</script>' }] },
    ]);
  });
});

describe("parseInline", () => {
  test("reads bold text and links", () => {
    expect(parseInline("See **our [support](/support) page** now")).toEqual([
      { type: "text", value: "See " },
      {
        type: "strong",
        children: [
          { type: "text", value: "our " },
          { type: "link", href: "/support", children: [{ type: "text", value: "support" }] },
          { type: "text", value: " page" },
        ],
      },
      { type: "text", value: " now" },
    ]);
  });

  test("leaves the design's [X] markers alone", () => {
    expect(parseInline("within [X] days [to confirm].")).toEqual([
      { type: "text", value: "within [X] days [to confirm]." },
    ]);
  });

  test("reads backslash escapes", () => {
    expect(parseInline(String.raw`\*\*not bold\*\*`)).toEqual([
      { type: "text", value: "**not bold**" },
    ]);
  });

  test.each(["https://example.com/a", "mailto:hello@example.com", "/terms"])(
    "allows the link %s",
    (href) => {
      expect(parseInline(`[a](${href})`)).toEqual([
        { type: "link", href, children: [{ type: "text", value: "a" }] },
      ]);
    },
  );

  test.each(["javascript:alert", "//evil.example", "http://example.com", "data:text/html,x"])(
    "refuses the link %s",
    (href) => {
      expect(() => parseInline(`[a](${href})`)).toThrow(/Links must start/);
    },
  );
});
