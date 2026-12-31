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

- **Policy text** (terms, privacy, refund and cancellation, items we can't store) will be Markdown
  files. Part 1.7 decides how they are loaded.
- **Prices, rules and contact details are never written here.** They come from
  [`packages/config`](../../../packages/config/README.md). A text that needs one is a function, or
  the page adds it from `settings`:

  ```ts
  import { formatRupees, settings } from "@elite-cloak-room/config";

  export const ctaText = `Plans from ${formatRupees(settings.plans.basic.pricePaise)} for ${settings.storage.includedDays} days.`;
  ```

Import a module that uses `settings` in server components only, and pass client components the few
values they need, as their props.
