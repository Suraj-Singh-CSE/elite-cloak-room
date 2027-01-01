# Website

Next.js and TypeScript app for the public pages, account screens, booking flow
and student dashboard.

## Run it

Install once from the repository root with `npm ci`, then run these from the
root:

| Command | What it does |
| --- | --- |
| `npm run dev` | Development server on <http://localhost:3000> |
| `npm run build` | Production build |
| `npm run start --workspace web` | Serve the production build |
| `npm run lint` | ESLint, with no warnings allowed |
| `npm run typecheck` | Generate route types, then run TypeScript |
| `npm test` | Tests of the website and of the settings file |

To use another port: `npm run dev -- --port 4000`.

Next.js collects anonymous usage data by default. To turn it off on your
machine, run `npx next telemetry disable` in this folder.

## Structure

| Path | Contents |
| --- | --- |
| `src/app` | Root layout and 404 page |
| `src/app/(site)` | Public pages, with the navbar and footer around them. The folder name is not part of the address |
| `src/app/component-sheet` | All shared components on one page, to compare with Figma |
| `src/components/ui` | Shared components |
| `src/components/layout` | Navbar, footer and page width |
| `src/components/sections` | Building blocks of the public pages |
| `src/components/illustrations` | Drawings made in code, such as the suitcase of the 404 page |
| `src/components/policies` | Layout, menu and text of the policy pages |
| `src/content` | Text of the public pages, and the policies as Markdown; see its [README](src/content/README.md) |
| `src/config` | Contact details from the settings file, ready for the navbar and footer |
| `src/lib` | Small helpers, every page address in `routes.ts`, and `pageMetadata` for search engines |
| `src/fonts` | Lato font files and their licence |
| `src/styles` | Design tokens |
| `public/illustrations` | Drawings exported from Figma as SVG, such as `india-map.svg`. Photos are not kept here until their licence is known |
| `next.config.ts` | Next.js settings and security headers |
| `src/proxy.ts` | Content Security Policy with a new nonce for every page; the policy is in `src/lib/content-security-policy.ts` |
| `src/app/sitemap.ts`, `src/app/robots.ts` | `/sitemap.xml` (the pages in `builtRoutes`) and `/robots.txt` |
| `src/app/opengraph-image.tsx`, `src/app/icon.tsx` | Link preview image and browser tab icon, drawn in code |

Import from `src` with the `@/` alias, for example `@/fonts`.

## Prices, rules and contact details

They come from [`packages/config`](../packages/config/README.md); never write them in a component.

- The website only displays prices. The backend works out what is charged.
- Read the settings in server components and pass client components only what they need. This is why
  `Navbar`, which can be part of a client component, gets its social links from outside.
- A phone number or email address that is unknown or not confirmed is shown as text, never as a link.

## Page titles and search engines

Every public page exports its metadata with `pageMetadata`, so that it gets a title, a description, a
canonical address and Open Graph (link previews):

```ts
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";

export const metadata = pageMetadata({
  title: "Pricing",
  description: "Simple, student-friendly plans for storing your things over the break.",
  path: routes.pricing,
});
```

The addresses start with the website's own address, from the `SITE_URL` variable, such as
`https://elitecloakroom.com`. Without it, `http://localhost:3000` is used, which is right on your own
computer only. Set it for every deployment, then build again; it is read during the build, like
`SHOW_COMPONENT_SHEET`. A wrong value, such as one with a path, stops the build with an explanation.

Every page also gets the link preview image from `src/app/opengraph-image.tsx`. `/sitemap.xml` lists
the pages in `builtRoutes` (`src/lib/routes.ts`), and `/robots.txt` keeps search engines out of
`/component-sheet` and `/dashboard`.

## Content Security Policy

`src/proxy.ts` sends a strict policy with a new nonce on every page, so only the scripts Next.js
wrote can run; [docs/security.md](../docs/security.md#the-website-today) has the details. This is
why every page is rendered when it is requested (`connection()` in `src/app/layout.tsx`) and the build
lists the pages as `ƒ` (dynamic). `SITE_URL` and `SHOW_COMPONENT_SHEET` are still read when the site
is built: `next.config.ts` writes their values into the build.

Anything from another website, such as a script, a font, an image or an API, is blocked until it is
added to `src/lib/content-security-policy.ts`. If the browser console shows "Refused to load", that
is the reason.

## Design tokens

All colours, font sizes, corner radii, shadows and layout sizes are in
[`src/styles/tokens.css`](src/styles/tokens.css). Change a value there and it
changes everywhere on the site.

| Token | Classes it creates |
| --- | --- |
| `--color-navy` | `bg-navy`, `text-navy`, `border-navy` |
| `--text-body` | `text-body`, which also sets the line height |
| `--radius-md` | `rounded-md` |
| `--shadow-card` | `shadow-card` |
| `--container-site` | `max-w-site` |
| `--spacing-gutter` | `px-gutter`, `gap-gutter` |

- Tailwind's own colours, font sizes, radii and shadows are turned off. A class
  such as `bg-blue-500` or `text-sm` does nothing.
- `rounded-xs` to `rounded-4xl` exist but have the design's sizes, not
  Tailwind's. Use `rounded-full` for pills and circles.
- Spacing uses Tailwind's 4px step: `p-4` is 16px and `p-2.5` is 10px.
- Do not write values such as `bg-[#2c2d5b]` in components. If a value is
  missing, add a token.

## Components

Import each one from its own file: `import { Button } from "@/components/ui/button"`.

| Component | Main options |
| --- | --- |
| `Button`, `ButtonLink` | `variant`: primary, accent, outline, outline-accent, outline-on-navy, neutral, danger, white, whatsapp. `size`: xl (56px), lg (52px), md (48px), sm (44px). `fullWidth`, `leadingIcon`, `trailingIcon`. `Button` also has `loading` and `loadingText` |
| `Link` | `variant`: accent, muted, on-navy |
| `Input` | `label`, `hint`, `error`, `success`, `optional`, `prefix` (such as "+91") |
| `PasswordInput` | As `Input`, with a show/hide button instead of `prefix` and `success`. `autoComplete` is required |
| `Textarea` | As `Input`, without `prefix`; `rows` sets the height |
| `Checkbox` | `label` (may contain links), `error`, `size`: sm, md |
| `Badge` | `tone`: lavender, success, warning, coral-soft, neutral, navy, coral. `size`: xs, sm, plan, status. `dot` |
| `Pill` | `size`: sm (32px), md (39px) |
| `Card` | `variant`: elevated, bordered, lavender, navy. `as`, `flush` |
| `Icon` | `name`: the names in Figma. `size` (24), `label` for icons without text beside them |
| `IconTile` | `name`. 42px lavender square with an icon |
| `BrandIcon` | `name`: facebook, x, whatsapp, instagram. `size` (30) |
| `SectionTitle` | Bold part in `<strong>`: `<strong>Add</strong>-ons`. `as`: h2, h3. `id` |

These are in `@/components/sections`. They are the building blocks of the public pages:

| Component | Main options |
| --- | --- |
| `PageHero` | The lavender band with the page's `<h1>`. `eyebrow`, `title` (coral part in `<em>`), `lead`. `size`: default, compact (policy pages) |
| `PageSection` | One band of a page: `background` (white, page, lavender, page-lavender), `spacing` (md 80px, lg 100px for the home page), `heading` (the props of `SectionHeading`), `id` |
| `SectionHeading` | `SectionTitle` with `eyebrow` and `subtitle`. `align`: left, center. `as`, `id` |
| `CtaBand` | The navy "Ready to go home light?" band. `title` (coral part in `<em>`), `text`, `primaryAction`, `secondaryAction` |
| `FaqAccordion` | `items` (`id`, `question`, `answer`), `allowMultiple`, `defaultOpen`, `background` of the section (white, page), `headingLevel` |
| `PlanCard` | `name`, `tagline`, `badge`, `pricePaise`, `pricePrefix` ("From"), `priceUnit`, `features`, `action` (without `href` the button is disabled, for a plan that cannot be booked yet), `featured`, `actionVariant` |
| `StepList`, `StepCard` | `steps` (`id`, `title`, `description`, `points`, `media`, `mediaBackground`: lavender, page). `variant`: panel (How it works), plain (home page). `firstMedia`: start, end |
| `FeatureCard` | `icon`, `title`, `description`. `variant`: lavender, white. `layout`: stacked, inline (icon beside the text). `as`: div, li, article |
| `CampusCard` | `name`, `description`, `status`: live, coming-soon |
| `PresenceSection` | "Our Presence" with the map, from `settings.locations`. `locations`, `notify` (from `notifyTarget` in `lib/presence.ts`), `background`: lavender, page-lavender |
| `CheckList` | `items`. `size`: sm (plan cards), md (steps). `tone`: success, coral |

- Pass prices in paise from the settings file; `PlanCard` formats them. A test fails if a section
  component contains a "₹" followed by a digit.
- Headings inside cards and lists are `<h3>` by default, for use under a section's `<h2>`. Change
  `headingLevel` or `as` if the page needs another level.
- Illustrations are passed in as `media`, with their alt text. They come with the pages.

These are in `@/components/layout`:

| Component | Main options |
| --- | --- |
| `Navbar` | `socialLinks`: `<MenuSocialLinks />`, required. `account`: the student's name and phone, and `onLogout`; leave it out for visitors. `notificationCount` shows the bell. `variant`: site, dashboard |
| `Footer` | `contact`, `socialProfiles`; both come from the settings file by default |
| `SiteShell` | Navbar, `<main>` and footer. Used by the public layout and the 404 page. `mainClassName` |
| `Container` | Centres content at the site's width |

- They also accept the normal HTML attributes and `ref`.
- `className` is for margins and width. It cannot reliably replace a size or
  colour the component already sets; use the options for that.
- Use `ButtonLink` to go to a page and `Button` to do something.
- `Link` and `ButtonLink` open other websites in a new tab, with
  `rel="noopener noreferrer"`.
- Icons are drawn by `lucide-react`. Add new ones to the list in `icon.tsx`. Buttons set the icon
  size themselves.
- Each layout needs one `<main id="main-content" tabIndex={-1}>`, for the skip link in the root
  layout. Pages inside `(site)` already have it.
- Links preload only pages that are built, so that no link loads a 404 in the background.
  `Link` and `ButtonLink` do this by themselves; a plain `next/link` needs
  `prefetch={prefetchFor(href)}`. When you build a page, add its address to `builtRoutes` in
  `src/lib/routes.ts`; it then also appears in the sitemap.
- The keyboard focus ring is set once, in `src/app/globals.css`.

## Component sheet

One page shows every design token and shared component with its options, to compare with Figma. Run
`npm run dev` and open <http://localhost:3000/component-sheet>.

A production build answers with the 404 page at that address. To include the sheet, for example in a
test deployment, set the variable when building:

```bash
SHOW_COMPONENT_SHEET=true npm run build
```

On Windows, put `SHOW_COMPONENT_SHEET=true` in `web/.env.local` and run `npm run build`. The variable
is read during the build, so changing it needs a new build. Search engines are told not to index the
page.

When you add a component or an option, add it to `src/app/component-sheet/_sections`. New icons
appear on their own. A new colour, font size, radius or shadow goes in `token-names.ts` there; a test
fails if it is missing.

## Tests

`npm test` runs Vitest with Testing Library in a simulated browser. Tests sit
next to the component, for example `button.test.tsx`, and check behaviour such
as labels, keyboard use and blocked clicks. They do not check how things look.

## Font

Lato 2.0 is self-hosted in weights 300, 400, 500, 600, 700, 800 and 900. The
files come unmodified from the `lato-font` npm package (3.0.0) and are under the SIL
Open Font License; see [`src/fonts/OFL.txt`](src/fonts/OFL.txt). "Lato" is a
reserved font name, so changed or subsetted files must not keep that name.

`src/fonts/index.ts` overrides the font's ascent and descent in CSS, because the
files place text higher in the line than Lato does in Figma.

## Versions held back

TypeScript stays on 6.0 because the Next.js lint rules do not support
TypeScript 7 yet.
