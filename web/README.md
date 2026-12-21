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
| `src/config` | Contact details from the settings file, ready for the navbar and footer |
| `src/lib` | Small helpers, and every page address in `routes.ts` |
| `src/fonts` | Lato font files and their licence |
| `src/styles` | Design tokens |
| `next.config.ts` | Next.js settings and security headers |

Import from `src` with the `@/` alias, for example `@/fonts`.

## Prices, rules and contact details

They come from [`packages/config`](../packages/config/README.md); never write them in a component.

- The website only displays prices. The backend works out what is charged.
- Read the settings in server components and pass client components only what they need. This is why
  `Navbar`, which can be part of a client component, gets its social links from outside.
- A phone number or email address that is unknown or not confirmed is shown as text, never as a link.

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
- `rounded-xs` to `rounded-3xl` exist but have the design's sizes, not
  Tailwind's. Use `rounded-full` for pills and circles.
- Spacing uses Tailwind's 4px step: `p-4` is 16px and `p-2.5` is 10px.
- Do not write values such as `bg-[#2c2d5b]` in components. If a value is
  missing, add a token.

## Components

Import each one from its own file: `import { Button } from "@/components/ui/button"`.

| Component | Main options |
| --- | --- |
| `Button`, `ButtonLink` | `variant`: primary, accent, outline, outline-on-navy, neutral, danger, white, whatsapp. `size`: lg (52px), md (48px), sm (44px). `fullWidth`, `leadingIcon`, `trailingIcon`. `Button` also has `loading` and `loadingText` |
| `Link` | `variant`: accent, muted, on-navy |
| `Input` | `label`, `hint`, `error`, `success`, `optional`, `prefix` (such as "+91") |
| `PasswordInput` | As `Input`, with a show/hide button instead of `prefix` and `success`. `autoComplete` is required |
| `Textarea` | As `Input`, without `prefix`; `rows` sets the height |
| `Checkbox` | `label` (may contain links), `error`, `size`: sm, md |
| `Badge` | `tone`: lavender, success, warning, coral-soft, neutral, navy, coral. `size`: sm, plan, status. `dot` |
| `Pill` | `size`: sm (32px), md (39px) |
| `Card` | `variant`: elevated, bordered, lavender, navy. `as`, `flush` |
| `Icon` | `name`: the names in Figma. `size` (24), `label` for icons without text beside them |
| `IconTile` | `name`. 42px lavender square with an icon |
| `BrandIcon` | `name`: facebook, x, whatsapp, instagram. `size` (30) |
| `SectionTitle` | Bold part in `<strong>`: `<strong>Add</strong>-ons`. `as`: h2, h3. `id` |
| `PageHeader` | `eyebrow`, `title` (coral part in `<em>`), `lead` |

These are in `@/components/layout`:

| Component | Main options |
| --- | --- |
| `Navbar` | `socialLinks`: `<MenuSocialLinks />`, required. `account`: the student's name and phone, and `onLogout`; leave it out for visitors. `notificationCount` shows the bell. `variant`: site, dashboard |
| `Footer` | `contact`, `socialProfiles`; both come from the settings file by default |
| `SiteShell` | Navbar, `<main>` and footer. Used by the public layout and the 404 page |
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
- Links in the navbar and footer do not preload their pages yet, because most do not exist. See
  `menuPrefetch` in `src/lib/routes.ts`.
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
