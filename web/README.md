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

To use another port: `npm run dev -- --port 4000`.

Next.js collects anonymous usage data by default. To turn it off on your
machine, run `npx next telemetry disable` in this folder.

## Structure

| Path | Contents |
| --- | --- |
| `src/app` | Routes, root layout, 404 page and error page |
| `src/fonts` | Lato font files and their licence |
| `next.config.ts` | Next.js settings and security headers |

Import from `src` with the `@/` alias, for example `@/fonts`.

## Font

Lato 2.0 is self-hosted in weights 300, 400, 500, 600, 700, 800 and 900. The
files come unmodified from the `lato-font` npm package (3.0.0) and are under the SIL
Open Font License; see [`src/fonts/OFL.txt`](src/fonts/OFL.txt). "Lato" is a
reserved font name, so changed or subsetted files must not keep that name.

## Versions held back

TypeScript stays on 6.0 because the Next.js lint rules do not support
TypeScript 7 yet.
