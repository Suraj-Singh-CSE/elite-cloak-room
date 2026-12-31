# Page content

The words of the public pages live here, apart from the components that show them. Then a text can
be changed without touching layout code, and pages built at the same time do not edit the same
files.

- **Page text** is a typed TypeScript module per page, such as `pricing.ts` or `how-it-works.ts`. Use
  the prop types of the section components, so TypeScript reports a missing or misspelt field:

  ```ts
  import type { FaqItem } from "@/components/sections/faq-accordion";

  export const pricingFaq: FaqItem[] = [
    { id: "when-do-i-pay", question: "When do I pay?", answer: "When you book." },
  ];
  ```

- **Policy text** (terms, privacy, refund and cancellation, items we can't store) is a Markdown file
  per policy in `policies`, named after the page's address. See [Policies](#policies) below.
- **Prices, rules and contact details are never written here.** They come from
  [`packages/config`](../../../packages/config/README.md). A text that needs one is a function, or
  the page adds it from `settings`:

  ```ts
  import { formatRupees, settings } from "@elite-cloak-room/config";

  export const ctaText = `Plans from ${formatRupees(settings.plans.basic.pricePaise)} for ${settings.storage.includedDays} days.`;
  ```

Import a module that uses `settings` in server components only, and pass client components the few
values they need, as their props.

## Policies

Each file starts with its frontmatter, then the numbered sections:

```md
---
title: Terms of Use
slug: terms
lastUpdated: 2027-01-15
summary: The text of the "In short" box, also shown by search engines.
draftNote: The red note shown while the text is a draft. Remove the line to hide the note.
---

## 1. About the service

Paragraphs, **bold** text, [links](/support), and lists that start with "- " or "1. ".
```

- `slug` is the file name without `.md`. A date such as `2027-01-15` is shown as "15 January 2027";
  any other text, such as `"[date]"`, is shown as it is.
- Use `##` for the sections and `###` below them. The page already has its `<h1>` and the policy's
  title.
- A price is written as the path of its setting in double braces: `{{storage.extraWeekPaise}}` shows
  "₹149". Only settings whose name ends in `Paise` can be used, and the build stops if the setting is
  missing or has no value yet. A test fails if a "₹" followed by a digit is typed in a policy.
- HTML is not read. A tag such as `<b>` is shown as text. Links may start only with `/`, `https://`
  or `mailto:`; any other link stops the build.
- A new policy also needs an entry in `src/lib/policies/policy-list.ts`, an address in
  `src/lib/routes.ts` and a page in `src/app/(site)`.

The files are read by `src/lib/policies` while the site is built. It is a small reader written for
these files rather than a Markdown library: it turns the text into data that React shows as text, so
there is no HTML to clean, and it adds no library to keep up to date.
