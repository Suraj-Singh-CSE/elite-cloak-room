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
| `src/lib/api` | The API client: login state in memory, refresh, typed calls, errors; see [Login and the API](#login-and-the-api) |
| `src/components/auth` | `AuthProvider` and `useAuth()`, `RequireAuth`, the loading state of D-B5, the parts of the account screens (`AccountLayout`, `PasswordChecklist`, `StepProgress`, `CodeForm`, `form-parts.tsx`), and the D17 and D18 pop-ups with `LogoutFlow` |
| `src/test` | Helpers for tests, such as a fake API, and the security checks that cover several pages (see [Tests](#tests)) |
| `src/fonts` | Lato font files and their licence |
| `src/styles` | Design tokens |
| `public/illustrations` | Drawings exported from Figma as SVG, such as `india-map.svg`. Photos are not kept here until their licence is known |
| `next.config.ts` | Next.js settings and security headers |
| `src/proxy.ts` | Content Security Policy with a new nonce for every page; the policy is in `src/lib/content-security-policy.ts` |
| `src/app/sitemap.ts`, `src/app/robots.ts` | `/sitemap.xml` (the pages in `sitemapRoutes`) and `/robots.txt` |
| `src/app/opengraph-image.tsx`, `src/app/icon.tsx` | Link preview image and browser tab icon, drawn in code |

Import from `src` with the `@/` alias, for example `@/fonts`.

## Login and the API

The website talks to the backend from the browser. Its address is `NEXT_PUBLIC_API_URL`, such as
`https://api.elitecloakroom.com`; without it, `http://localhost:8080` is used (the backend of
`npm run dev`, see [backend/README.md](../backend/README.md)). Like `SITE_URL`, it is written into the
build: set it for every deployment, then build again. It must be an `http` or `https` origin without
a path, and `https` in a production build unless the API is on `localhost`; otherwise the build
stops. It is also the one other address in `connect-src` of the Content Security Policy. The
backend must list the website's address in `WEB_ORIGIN` (for example `http://localhost:3000`).

To try login on your own computer, start PostgreSQL, Redis and the backend with the `dev` profile
(the codes are written to the backend's log), then `npm run dev`.

### How it works

| Part | File | What it does |
| --- | --- | --- |
| API address | `src/lib/api/api-url.ts`, `config.ts` | Checks `NEXT_PUBLIC_API_URL`; `apiOrigin` |
| Client | `src/lib/api/client.ts` | `fetch` for the API; holds the access token **in memory only**; `publicRequest`, `authorizedRequest`, `refreshSession`, `logoutSession`, `logoutAllSessions` |
| Calls | `src/lib/api/auth-api.ts` | One typed function per address: `signUpStart`, `signUpResend`, `signUpVerify`, `signUpComplete`, `loginWithPassword`, `requestLoginOtp`, `loginWithOtp`, `getMe`, `forgotPasswordRequest`, `forgotPasswordVerify`, `forgotPasswordReset`, `changePassword` |
| Errors | `src/lib/api/api-error.ts`, `error-reasons.ts` | `ApiError { status, reason, detail, retryAfter, fieldErrors, passwordProblems, requestId }`; `status` 0 means the API could not be reached |
| Messages | `src/content/auth-errors.ts` | `messageForError(error)`, `passwordProblemLines(error)`: the text for every `reason` |
| Login state | `src/components/auth/auth-provider.tsx` | `AuthProvider` (in the root layout), `useAuth()`, `LogoutRequestProvider` |
| Protected pages | `src/components/auth/require-auth.tsx` | `RequireAuth` |
| After login | `src/lib/safe-next-path.ts` | `safeNextPath(next)`, `loginHref(path)`; `loginLink(next)`, `signUpHref(next)` and `withNextPath(path, next)` for links between the account pages |

- **`useAuth()`** gives `status` (`loading`, `signed-out`, `signed-in`), `user` (from
  `GET /api/v1/me`: `fullName`, `phoneMasked`, `email`, `role`, `hasPassword` …), and
  `loginWithTokens(tokens)`, `logout()`, `logoutAll()`, `refreshUser()`. Outside an `AuthProvider`
  (tests, the component sheet) it reports a visitor.
- **On load** the provider asks for a new access token with the refresh cookie once, then loads
  the user. Pages render at once; only what reads `useAuth()` waits. A minute before the access
  token runs out (15 minutes), it gets a new one, but only while the tab is visible.
- **After a login or a finished sign-up**, pass the API's answer to `loginWithTokens`:

  ```tsx
  const { loginWithTokens } = useAuth();
  const tokens = await loginWithPassword({ identifier, password });
  await loginWithTokens(tokens);
  router.replace(safeNextPath(searchParams.get("next")));
  ```

- **Errors:** catch `ApiError` and show `messageForError(error)`. Choose by `error.reason`, never by
  `error.detail`. A 429 has `retryAfter` (seconds) for a timer; a 422 `password-rules` has
  `passwordProblems`, a 400 `invalid` has `fieldErrors`. A new reason in the backend makes
  `error-reasons.test.ts` fail until it has a message.
- **Protected pages:** wrap the content in `<RequireAuth>`. A visitor is sent to
  `/login?next=<the page>`; the login page sends them back with `safeNextPath`, which accepts only a
  path on this site (no `//`, backslashes, schemes or encoded tricks) and falls back to the home
  page (`defaultNextPath`; the dashboard once it exists, Phase 4). A refused `next` is dropped from
  `loginHref`, which then gives plain `/login`.
- **"Book Now"**: `ButtonLink` and `Link` to `/book` lead a visitor to `/login?next=/book` and a
  logged-in student to `/book`, by themselves (`AuthAwareLink`, `needsLogin` in
  `src/lib/auth-links.ts`).
- **Navbar:** `SiteShell` uses `SiteNavbar`, which shows "Login / Sign up" to visitors and the
  account chip and menu (D-B6) to a logged-in student. While the login is checked, "Login / Sign up"
  keeps its place but is hidden. `SiteShell` wraps everything in `LogoutFlow`, so "Logout" opens the
  D18 pop-up first (see [Log out](#log-out-d18)). Another layout, such as the dashboard's, wraps its
  navbar in `LogoutFlow` too.

### Rules

- **Never store the access token**: not in `localStorage`, `sessionStorage`, a cookie, the address
  or a BroadcastChannel message. Only `client.ts` holds it. A test checks this.
- **Call the API only through `src/lib/api`.** It sends the token and cookies only where they
  belong (cookies only to the `/api/v1/auth` addresses that use the refresh cookie), refreshes once
  for all waiting calls, retries once, and never refreshes after a 401 of login, sign-up or "Forgot
  password".
- **Never redirect to `next` without `safeNextPath`.**
- **Never tell whether an account exists** in a message; the API does not either.

Tests mock `fetch` with `src/test/fake-api.ts`.

### Sign-up screens

`/sign-up` (D-B1 in Figma) has the three steps on one page, as the state of
`app/(site)/sign-up/_parts/sign-up-flow.tsx`. Nothing typed there goes into the address, and the
fields have no `name`, so a form sent before JavaScript has loaded sends nothing.

| Step | Figma | What happens |
| --- | --- | --- |
| 1 · Details | 2215:355 | Full name, mobile number (+91) and an optional email, checked in the browser as the backend checks them (`_parts/validate.ts`), then `signUpStart`. Going back with the same number while its code is fresh, or after it was verified, sends no new code |
| 2 · Verify phone | 2219:28 | The masked number from the API (`codeSentTo`), the code in `OtpInput` (one field with `autocomplete="one-time-code"`, drawn as 6 boxes; pasting works), "Resend" after the countdown from `resendAfter`, "Change" back to step 1, and "Already have an account? Login". `signUpVerify` gives the ticket, which is kept only in React state |
| 3 · Password | 2217:28 | Password and confirmation with the live checklist of `lib/password-rules.ts` (the rules of `PasswordPolicy`), WhatsApp updates (off), the terms (links open in a new tab). `signUpComplete`, then `loginWithTokens`, then `/welcome` |
| Welcome | 2227:100 | `/welcome`: the D-B7 pop-up over the home page, inside `RequireAuth`, with the first name from `/me`. Its button goes to `next`, otherwise to the home page until the dashboard exists |

- **`next`** (`/sign-up?next=/book`) is checked with `safeNextPath` on the server, kept in state,
  and passed to `/welcome?next=…` and to the login links. A refused value is dropped.
- **Errors** (D-B5) use `messageForError` and `reasonMessages`: field errors under the fields, the
  rest in a `Banner` above the button. A 429 counts down from `retryAfter` with the button disabled;
  no network offers "Try again"; `verification-expired` goes back to step 1; `phone-not-available`
  offers the login; `email-not-available` goes back to step 1 with the ticket still valid. The
  design's "An account with this mobile number already exists" on step 1 is never shown, because the
  API never tells.
- **Switches:** "Continue with Google" is not shown (`googleLogin` is off and not part of Phase 2);
  there is no referral code field, whatever `referral` says, until the sign-up API accepts one
  (Phase 4).
- **Logged-in visitors** of `/sign-up` go to `next` or the home page.
- **Search engines:** both pages use `pageMetadata({ …, noindex: true })` and are in `builtRoutes`
  (links to them are preloaded) but not in `sitemapRoutes` (the sitemap).

### Login screens

`/login` (D-B2 in Figma) is `app/(site)/login/_parts/login-flow.tsx`: the Password and OTP tabs and
the "Enter the code" step, as state of one page. As on sign-up, nothing typed goes into the address
and the fields have no `name`.

| Screen | Figma | What happens |
| --- | --- | --- |
| Password tab | 2215:474 | "Email or mobile number" and the password with show/hide, then `loginWithPassword`. "Forgot password?" goes to `/forgot-password`, "New here? Create an account" to `signUpHref(next)`, both keeping `next`. The password is cleared after every attempt |
| OTP tab | 2226:28 | The mobile number (+91), then `requestLoginOtp` |
| Enter the code | 2226:144 | `OtpInput`, the masked number from the API with "Change", "Resend" after the countdown from `resendAfter`, then `loginWithOtp`. Going back with the same number while its code is fresh sends no new code |
| From "Book Now" | 2226:246 | When `next` is `/book` or below it: the lavender banner "Login or sign up to continue your booking." and "Login to continue booking." |

- **After login:** `loginWithTokens`, then `router.replace(safeNextPath(next))`: `next` when it is a
  safe path on this site, otherwise the home page. `next` is checked on the server first
  (`page.tsx`); a refused value is dropped from every link. A logged-in visitor of `/login` is sent
  there at once.
- **Errors** (D-B5) come from `messageForError`: `wrong-credentials` under the password field (one
  message for an unknown account and a wrong password); `password-login-paused` as a banner that
  counts down from `retryAfter`, with "Log in with a code", which opens the OTP tab with the number
  if one was typed; `too-many-attempts` and `resend-cooldown` count down with the button disabled;
  `code-not-accepted` under the code; `invalid-phone` under the number; no network and 503 as a
  banner.
- **Not built:** "Remember me" (every login lasts up to 30 days, the refresh token's life) and
  "Continue with Google" (`googleLogin` is off and not part of Phase 2). The plan named in the
  design's banner ("Your plan (Basic · ₹559) is saved") comes with the booking flow (Phase 3).

### Forgot password

`/forgot-password` (D-B4) is `app/(site)/forgot-password/_parts/forgot-password-flow.tsx`, also
state of one page.

| Step | Figma | What happens |
| --- | --- | --- |
| 1 · Number or email | 2221:294 | Checked in the browser (`lib/identifiers.ts`), then `forgotPasswordRequest`. "← Back to login" keeps `next` |
| 2 · Code | 2221:404 | "If +91 ***** ***10 belongs to an account, we've sent a 6-digit code to it" (for an email: "…to its mobile number"): the API answers the same for every identifier, so the screen never says whether an account exists. `forgotPasswordVerify` gives the ticket, kept only in React state |
| 3 · New password | 2221:506 | Password and confirmation with the checklist of sign-up (instead of the design's one-line hint), then `forgotPasswordReset`. A `password-rules` error keeps the ticket; `verification-expired` goes back to step 1 with an info banner |
| 4 · Done | 2221:614 | "Go to login", keeping `next`. If this browser was logged in, it logs out here, because the reset ended every login |

Logged-in students may use it too: D17 links to it for a forgotten current password.

### Change password (D17)

`ChangePasswordDialog` (`components/auth/change-password-dialog.tsx`, 2335:199) is the pop-up of
the dashboard: current password ("Forgot your current password? Reset with phone OTP →" goes to
`/forgot-password`), new password with the strength bar (`lib/password-strength.ts`, only a hint)
and the checklist ("Not the same as your old password" instead of "Not your mobile number", which
the dashboard cannot check), confirmation with "Passwords match", and the safety note. It calls
`changePassword`; on success it closes and the page shows the D17 toast "Password updated. Other
devices were logged out." (`Toast`).

```tsx
const [open, setOpen] = useState(false);
const [changed, setChanged] = useState(false);
<ChangePasswordDialog open={open} onClose={() => setOpen(false)} onChanged={() => setChanged(true)} />
<Toast open={changed} onClose={() => setChanged(false)}>{changePasswordText.updated}</Toast>
```

Errors: `current-password-wrong` under the current password; `password-rules` under the new one;
`no-password` as a banner with a link to "Forgot password"; `too-many-attempts` counts down with the
button disabled; `password-changed-meanwhile`, `account-not-active`, no network as a banner;
`login-ended` logs out and goes to `/login?next=<this page>`.

**Temporary page:** until the profile page exists (Phase 4), `/account/password`
(`app/(site)/account/password`) shows a "Login & security" card inside `RequireAuth` with the pop-up
open, and "Change password" in the account menu leads there. It is `noindex` and not in the
sitemap. In Phase 4, open the pop-up from "Change" on the profile page, remove the page and its
menu item, and drop `routes.accountPassword`.

The pop-ups use `Modal` (`components/ui/modal.tsx`): a modal `<dialog>`, so the page behind cannot
be reached; Escape closes it (not during a request); the focus starts on the element with
`data-autofocus` and goes back to the opener when it closes (or to the button of the menu the opener
was in).

### Log out (D18)

`LogoutFlow` (`components/auth/logout-flow.tsx`) gives every "Logout" inside it (the account menu and
the mobile menu) to a `LogoutRequestProvider` that opens `LogoutDialog` (2335:430). "Stay logged in"
closes it; "Log out" calls `logout()`, or `logoutAll()` when "Log out from all devices" is ticked,
then goes to the home page. If `logoutAll()` fails, the pop-up says why and stays: the student is
still logged in. After a logout in this tab, `useAuth().loggedOutHere` is true until the next login,
and `RequireAuth` then leads to the home page instead of the login, so logging out on a protected
page does not end on the login screen.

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
the pages in `sitemapRoutes` (`src/lib/routes.ts`), and `/robots.txt` keeps search engines out of
`/component-sheet` and `/dashboard`. A page that exists but should not be found, such as sign-up,
passes `noindex: true` to `pageMetadata` (a `noindex, follow` robots tag) and goes only in
`builtRoutes`, not in `sitemapRoutes`.

## Content Security Policy

`src/proxy.ts` sends a strict policy with a new nonce on every page, so only the scripts Next.js
wrote can run; [docs/security.md](../docs/security.md#the-website-today) has the details. This is
why every page is rendered when it is requested (`connection()` in `src/app/layout.tsx`) and the build
lists the pages as `ƒ` (dynamic). `SITE_URL` and `SHOW_COMPONENT_SHEET` are still read when the site
is built: `next.config.ts` writes their values into the build.

Anything from another website, such as a script, a font, an image or an API, is blocked until it is
added to `src/lib/content-security-policy.ts`. The backend API (`NEXT_PUBLIC_API_URL`) is already in
`connect-src`. If the browser console shows "Refused to load", that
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
| `PasswordInput` | As `Input`, with a show/hide button instead of `prefix`. `autoComplete` is required. `variant="dashboard"`: 14px bold labels and a 50px field (D17). `success` may contain a mark hidden from screen readers |
| `Textarea` | As `Input`, without `prefix`; `rows` sets the height |
| `Checkbox` | `label` (may contain links), `error`, `size`: sm, md |
| `Modal`, `ModalCloseButton` | `open`, `onClose`, `labelledBy`, `describedBy`, `initialFocus`, `busy`. A modal `<dialog>` for pop-ups such as D17 and D18 |
| `Toast` | `open`, `onClose`, `duration` (6 s). A short confirmation at the bottom right, such as D17's |
| `OtpInput` | `label` (for screen readers), `value`, `onChange(digits)`, `length` (6), `error`. One field drawn as boxes |
| `Banner` | `tone`: error (an alert), info, success. The message above a form's button |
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
| `Navbar` | `socialLinks`: `<MenuSocialLinks />`, required. `account`: the student's name and phone, and `onLogout`; leave it out for visitors. `accountPending` hides "Login / Sign up" while the login is checked. `notificationCount` shows the bell. `variant`: site, dashboard |
| `SiteNavbar` | `Navbar` with the login state of `useAuth()`. `onLogoutRequest` replaces what "Logout" does |
| `Footer` | `contact`, `socialProfiles`; both come from the settings file by default |
| `SiteShell` | `SiteNavbar`, `<main>` and footer. Used by the public layout and the 404 page. `mainClassName` |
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
  `src/lib/routes.ts`, and to `sitemapRoutes` too if search engines may index it.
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

Checks that cover several pages sit in `src/test`: since part 2.9, that no token, password, code or
ticket is written anywhere during login, sign-up and "Forgot password", that `?next=` never leads to
another site, and that the login pages get the Content Security Policy and the code has no inline
script or event handler. A new login page or flow belongs in them.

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
