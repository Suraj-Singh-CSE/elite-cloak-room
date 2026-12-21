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
| `npm test` | Component tests |

To use another port: `npm run dev -- --port 4000`.

Next.js collects anonymous usage data by default. To turn it off on your
machine, run `npx next telemetry disable` in this folder.

## Structure

| Path | Contents |
| --- | --- |
| `src/app` | Routes, root layout, 404 page and error page |
| `src/components/ui` | Shared components |
| `src/lib` | Small helpers |
| `src/fonts` | Lato font files and their licence |
| `src/styles` | Design tokens |
| `next.config.ts` | Next.js settings and security headers |

Import from `src` with the `@/` alias, for example `@/fonts`.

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

- They also accept the normal HTML attributes and `ref`.
- `className` is for margins and width. It cannot reliably replace a size or
  colour the component already sets; use the options for that.
- Use `ButtonLink` to go to a page and `Button` to do something.
- `Link` and `ButtonLink` open other websites in a new tab, with
  `rel="noopener noreferrer"`.
- Icons come from `lucide-react`. Buttons set the icon size themselves.
- The keyboard focus ring is set once, in `src/app/globals.css`.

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
