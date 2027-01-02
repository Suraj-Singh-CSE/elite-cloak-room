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
| `src/app/book` | The booking flow (C1–C9), with its own top bar; see [Booking flow](#booking-flow) |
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
| `public/illustrations` | Drawings exported from Figma: vectors as SVG, such as `india-map.svg`, and the design's raster illustrations as WebP at twice their size (`landing-hero.webp`, `step-*.webp`, `account-*.webp`), used with the owner's confirmation and listed in `src/lib/illustrations.ts` |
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
| Booking calls | `src/lib/api/booking-api.ts` | The same for bookings, addresses, dates and slots, and payments: `createBooking` (with `resumed`), `listBookings`, `getBooking`, `updateBooking(id, version, patch)`, `quoteBooking`, `cancelBooking`, `listAddresses`, `createAddress`, `updateAddress`, `deleteAddress`, `getAvailability`, `startPayment`, `verifyPayment`. No request type has a field for an amount |
| Errors | `src/lib/api/api-error.ts`, `error-reasons.ts` | `ApiError { status, reason, detail, retryAfter, fieldErrors, passwordProblems, visit, requestId }` (`visit`: `PICKUP` or `RETURN` of a `slot-*` error); `status` 0 means the API could not be reached |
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

## Booking flow

`/book` and the addresses below it are the booking flow (C1–C9 in Figma), part 3.5 onwards. It has
its own top bar ("Checkout top bar": the name, the 5-step stepper, "Need help? WhatsApp") instead of
the site's navbar, lives in `src/app/book` (outside `(site)`), and is only for a logged-in student:
`app/book/layout.tsx` wraps it in `RequireAuth`, so a visitor goes to `/login?next=<the page>`.

### Addresses

| Address | What it does |
| --- | --- |
| `/book` | "Book Now" leads here. `POST /api/v1/bookings` with `{plan: "BASIC", locationId: <the live location>, resumeDraft: true}`: the newest draft, or a new one. A new or untouched draft opens at once (`router.replace`); a resumed draft with progress shows C9's "You have an unfinished booking" with "Continue" and "Start over" (cancels it with its version and makes a new one). `too-many-drafts` explains and lists the open bookings; no network offers "Try again" |
| `/book/<id>` | Opens the step the draft was left at (`draftStep`) |
| `/book/<id>/<step>` | One step, 1–5. The booking's id (a UUID; the API answers 404 for one that is not the student's) and the step are all the address holds: no choice, name or price ever goes into it. An id that is not a UUID is not sent to the API |

`/book` is `noindex` (the metadata of `app/book/layout.tsx`, for every address below it too), not
in the sitemap, and in `builtRoutes`, so "Book Now" links are preloaded.

### How it fits together

| Part | File | What it does |
| --- | --- | --- |
| Settings and text | `app/book/layout.tsx`, `_flow/config.ts`, `src/content/booking.ts` | The layout reads settings.json on the server and gives the flow only `BookingConfig` (items, the live location, switches, the estimate's rules, the WhatsApp link) and `bookingText` (plain strings; `{name}` places are filled with `fill`). `useBookingSetup()` reads them |
| Provider | `_flow/booking-flow-provider.tsx` | `BookingFlowProvider` (in `app/book/[bookingId]/layout.tsx`) loads the booking and shows the skeleton or the error until it has it. `useBookingFlow()` gives the rest (below) |
| Step registry | `_flow/steps.ts` (types and rules), `_steps/index.ts` (the list) | One `StepDefinition` per step, each in its own file of `_steps` |
| Screen | `_flow/step-screen.tsx` | Chooses what `/book/<id>/<step>` shows (`screenFor`), lays out the step and the card on the right (`FlowBody`), and the "changed elsewhere" banner |
| Summary | `_flow/booking-summary.tsx`, `_flow/summary.ts` | "Your booking": plan, items, add-ons, pick-up, storage and return, the total and the step's Continue |
| States | `_flow/states.tsx` | Skeleton, "not found", no network, and `StateCard` for a state instead of a step |
| Parts | `_flow/step-layout.tsx`, `_flow/controls.tsx`, `_flow/format.ts` | `FlowBody`, `StepHeading` ("Step 2 of 5", the `<h1>`, the lead), `StepCard`; `QuantityStepper`, `Switch`; dates ("Sat 15 May"), slots ("11 AM – 1 PM") and addresses |

**`useBookingFlow()`**:

| | |
| --- | --- |
| `booking` | The `BookingView` as the API last answered it (`booking.version` included). Never changed in the browser |
| `update(patch)` | `PATCH` with the current version. Changes wait for each other, so each uses the newest version. Resolves with the new booking, or with `null` after `booking-changed`: the booking is loaded again and the info banner "This booking was changed in another tab…" is shown. Any other error is thrown (`ApiError`) for the step to show with `messageForError` |
| `goTo(step)` | Saves every step's unsaved choices (see `registerFlush`), saves `draftStep` (a failure there does not stop the student), then `router.push(/book/<id>/<step>)`. Does nothing for a step that may not be opened |
| `continueFrom(step)` | The summary's Continue: saves, checks the step's `canContinue`, then opens the next step |
| `refresh()` | Loads the booking again |
| `registerFlush(fn)` | A step gives what sends its unsaved choices (`() => Promise<boolean>`, false to stay); returns the unregister function. Use it in an effect |
| `setPreview(choices)` | Unsaved `addOns`, `packing` or `extraWeeks`, so the summary's estimate follows every click. Set it to null when the step unmounts |
| `saving`, `notice`, `dismissNotice`, `registry` | A change is being sent; the banner's state; the registry |

**Step registry.** `StepDefinition = { step, built, Component, canContinue?, Aside? }`:

- `Component` gets `{ step }` and renders the step's column: `StepHeading`, its cards, its "Back"
  link (`goTo(step - 1)`). It reads and changes the booking only through `useBookingFlow()`.
- `canContinue(booking)` says whether the step has what it asks for. The summary's Continue is
  disabled until it does, and a step opens by address only when every step before it can continue
  (otherwise the flow goes to the nearest one that can).
- `Aside` replaces the "Your booking" card, as C5's "Price details" with "Pay" does. Without it the
  card has Continue.
- `built: false` marks a placeholder. **A production build never shows one**: the step before it
  keeps Continue disabled with "The next step is coming soon. Your booking is saved.", and its
  address leads back to the nearest built step. `next dev` shows the placeholder, so the flow can be
  clicked through.
- `Provider` (optional) wraps the step's column and its `Aside` together, for state they share, as
  C5's terms box (in the column) and Pay (in the card) do.
- `confirmation` (`_steps/confirmation.tsx`) is C6, for a paid booking (CONFIRMED and later). It has
  its own address, `/book/<id>/confirmed` (`confirmedPath`); a paid booking opened at a step's
  address is sent there, and the top bar shows every step done.

**How parts 3.6 and 3.7 plug in.** They replace placeholder files and touch nothing else:

- 3.6: `_steps/pickup-step.tsx` (C3, `canContinue: (b) => b.pickup !== null`) and
  `_steps/storage-step.tsx` (C4), with `built: true`. `getAvailability`, `listAddresses`,
  `createAddress` and `update({ pickup })` / `update({ return })` are ready; `slot-*` errors carry
  `error.visit`.
- 3.7 (built): `_steps/pay-step.tsx` (C5, with an `Aside` and a `Provider`) and
  `_steps/confirmation.tsx` (C6), see [Step 5 · Review & pay](#step-5--review--pay).

**What each booking shows** (`screenFor`): a DRAFT shows its steps; AWAITING_PAYMENT shows step 5,
or an earlier step opened by address (C5's Edit; a change there makes it a DRAFT again), and step 5
only while a payment is on its way;
CONFIRMED and later the confirmation (`/book/<id>/confirmed`); CANCELLED and EXPIRED say so and offer
a new booking. (The read-only "waiting for payment" and "confirmed" cards of `step-screen.tsx` remain
for a registry whose step 5 or confirmation is not built.)

### Estimate and price

The card never sends or trusts a price of the browser. Before the booking is priced, its amounts
are an **estimate** from the pricing page's `estimate.ts` (the Basic plan, the add-ons, packing and
extra weeks, with the step's unsaved choices), labelled "Estimated total" with "An estimate. We work
out the final price when you review and pay." Once the API has priced it (`priceLines` set, status
AWAITING_PAYMENT or later), the card shows the API's lines and `totalPaise` only, labelled "Total".
No request type has a field for an amount, and the tests check that no PATCH body holds one.

### Step 1 and step 2

| Step | Figma | What happens |
| --- | --- | --- |
| 1 · Plan | 2246:29 | The three plans as radio cards. Basic is chosen; Group and Custom are shown as in the design with "Coming soon" and cannot be chosen (Phase 3b; the API refuses them too). "Not sure which plan? Try the price calculator →" goes to `/pricing#calculator`. Continue saves `draftStep` 2 |
| 2 · Items & add-ons | 2246:156 | "Included in Basic" from `plans.basic.includes`; one row with − / + for each item with `canBeAddOn` (0–20, the API's limit); packing (disabled with "Coming soon" while `features.packing` is off); "Note for our team" (at most 500 characters, with a counter). The add-ons and packing are sent 0.8 s after the last click as one PATCH of the whole add-ons; the note when the field loses focus; whatever is left when the student leaves the step. "Saving…" and "Saved" show beside "Add-ons"; a failed change says why, with "Try again" when a second try can help (no network, a limit, the server) and undone otherwise. "← Back to plans" saves first |

Differences from the design: the design's one "Extra box / bag" row is two rows, "Extra medium box"
and "Extra trolley / bag", because they are two items with their own ids in settings.json; Group and
Custom carry a "Coming soon" tag; the total is "Estimated total" with a note until the API prices
the booking; "Need help? WhatsApp" is text, not a link, until the number is known
(`contact.whatsapp`); C9's resume text says "Slots are held only once you reach payment" (the API
holds them when the booking is priced, not after payment). On phones, the stepper shows the circles
and the current step's name, the price of a plan goes under its tagline, and the card goes under
the step.

Tests: `_flow/booking-flow.test.tsx` (entry, resume, start over, errors, steps 1–2, conflicts,
the screens of bookings past the draft), `_flow/steps.test.ts`, `_flow/summary.test.ts`, `lib/api/booking-api.test.ts`;
they use `src/test/booking-fixtures.tsx` and the fake API.

### Step 3 and step 4

| Step | Figma | What happens |
| --- | --- | --- |
| 3 · Pick-up | 2247:28 | "Pick-up address": the live campus ("LPU Campus, Phagwara" with "LIVE") and the saved addresses (`listAddresses`) as radio cards, the default chosen first, each with "Edit"; "Add a new address" opens D15. "Pick-up date": the month calendar of `getAvailability` (PICKUP); "Time slot": the slots of the chosen date. The pick-up is saved (`update({ pickup: { date, slotId, addressId } })`) as soon as all three are chosen, and again when one of them changes. "← Back to items" |
| D15 · Add / edit address | 2327:654 | A `Modal` inside the flow: Hostel (hostel / block, room, landmark) or Home / Other (house / flat, street / area, city, state, PIN code, landmark), "Set as my default address" (checked for the first address, hidden for the default), Cancel and "Save address". Checked in the browser as the API checks (`visit/address-form.ts`: required fields, the database's lengths in characters, no control characters, a PIN code of 6 digits not starting with 0), then `createAddress` or `updateAddress`. Editing the chosen pick-up address saves the pick-up again, so the booking's copy has the new text |
| 4 · Storage & return | 2247:385 | "Storage period": "60 days included" with the range from the pick-up date (`includedUntil` of the API; the pick-up date is day 1, as the backend counts), "Extra weeks" with − / + (0 to `storage.maxExtraWeeks`). "When should we bring your things back?": "Decide later (recommended)", chosen first, saved as `return: { decideLater: true, extraWeeks }` (the extra weeks 0.8 s after the last click), or "Pick a date now": the RETURN calendar (`getAvailability` with `pickupDate`), its slots and "Drop-off address" (the pick-up address, or another saved one, or a new one in D15), saved as `return: { date, slotId, addressId }` once all are chosen. "Continue to review" (the step's `Aside`) |

**The calendar** (`_steps/visit/calendar.tsx`, used by both steps):

- **Fetching:** one `GET /api/v1/availability` per month shown (the first to the last day: at
  most 31 days, under the API's 62), by `useAvailability` (`visit/use-availability.ts`). Months
  already loaded are kept for the visit; `reload()` forgets them all (after a `slot-*` refusal). A
  month that is loading shows its dates disabled with "Loading dates…" (`aria-busy`); a failed one
  says why with "Try again". The first month is that of the chosen date, otherwise the current one
  (pick-up: the month of the first free date when nothing is left in the current one) or the month
  of the last included day (return).
- **Window:** ‹ and › page between the month of today and that of the API's `lastDate` (pick-up),
  or from the day after the pick-up to `includedDays − 1 + maxExtraWeeks × 7` days after it
  (return), as the backend's window.
- **Day states** (from the API, never worked out in the browser): AVAILABLE, FEW_LEFT ("Few left"),
  FULL ("Full", disabled), and PAST, CLOSED, TOO_SOON and OUTSIDE_WINDOW (disabled, grey). Step 3
  writes "Free" under the chosen date (`notice` FREE), "+₹99" on a same-day date and "−10%" on
  early-bird dates **only while** `features.sameDay` / `features.earlyBird` are on (early-bird from
  `discounts.earlyBird.fromDaysAhead` days after the API's `today`); with today's settings neither
  is shown, in the dates, the line under "Pick-up date" or the legend, because the server would
  not give them. Step 4 marks the last included day ("Last day", coral) and the dates with extra
  weeks ("+1 wk", from the API's `extraWeeks`).
- **Accessibility:** an ARIA `grid` named by the month, with column headers; every date is a
  button named by the date, its state and its line ("Saturday, 15 May 2027, available, free
  pick-up"); dates that cannot be booked keep `aria-disabled` and stay readable; the chosen one has
  `aria-selected` on its cell. One date is in the tab order; ← → move a day, ↑ ↓ a week, Home / End
  to the week's start and end, Page Up / Page Down a month, also into the next or previous month
  within the window. Time slots are buttons with `aria-pressed`; a full slot keeps
  `aria-disabled`.

**Errors:** a `slot-*` refusal of the visit (`error.visit`) shows the message under "Time slot"
(C9; `slot-full` names the slot), forgets the chosen slot, loads the dates again and offers "Or try
another date →" (focus to the calendar). `address-not-found` loads the addresses again and chooses
the default. Other errors show `messageForError` above the cards; `booking-changed` reloads the
booking (the flow's banner) and the step shows what the API has. An unfinished choice (a date
without a slot, "Pick a date now" without a date) keeps Continue and "Back" on the step with a note
saying what is missing (`registerFlush`). A change of a booking that waits for payment moves it
back to DRAFT on the server; the flow shows the answer as it is.

**Summary card** (`_flow/summary.ts`): the pick-up as "BH-4, Room 512 · Sat 15 May · 11 AM – 1
PM" with "Free" on the right (booked `visits.freeFromDaysAhead` days ahead or more), storage as
"60 days (15 May – 13 Jul) · 2 extra weeks · Drop-off: decide later" or "… · Drop-off: Wed 21 Jul ·
2 – 4 PM" with the extra weeks' estimate on the right (or "Free"). The step's unsaved extra weeks
go to the estimate at once (`setPreview({ extraWeeks })`); the server prices them at step 5.
Slots are written "9 – 11 AM" when both ends share AM or PM, as in the design.

**Steps 3–4 and the rest of the flow.** `pickup-step.tsx` has `canContinue: (b) => b.pickup !==
null`. The API shows "Decide later" as `return: null`, the same as a return not chosen yet, so step
4's `canContinue` asks for the pick-up only; an unsaved "Pick a date now" is held by the step's
flush instead. Shared files changed additively in part 3.6: `_flow/config.ts` (`locationCity`,
`visitRules`), `_flow/dates.ts` (new), `_flow/format.ts` (`formatShortAddress`,
`formatVisitShort`, the shorter slot), `_flow/summary.ts` (the lines above), `ContinueButton`'s
`label`, `src/content/booking.ts` (the C3, D15 and C4 text), `src/test/fake-api.ts` (`query` of a
call) and the new `src/test/visit-fixtures.ts` and `visit-api.tsx`.

Differences from the design: C3's address card has the saved addresses as radio cards with "Add a
new address" (D15's pop-up) instead of the hostel and room fields in the card, because a pick-up
needs a saved address (`addressId`); the campus is shown without a chevron, as there is one live
campus. "Hostel / block" is a text field, not a list, until the hostels are known. The line under
"Pick-up date" and the legend leave out same-day and early-bird while they are switched off (the
design shows "Same-day +₹99 · 14+ days ahead −10%"). C4's "Drop-off address" card is shown with
"Pick a date now" only: "Decide later" has no drop-off to save an address for (the dashboard asks
for it later). C4's return calendar, its slots and the note on extra weeks are not drawn in C4;
they follow C3 and the drop-off calendar of D15's page (the last included day with a coral line,
"+1 wk" for dates with extra weeks). "Continue to review" opens step 5 (part 3.7).

Tests: `_steps/pickup-step.test.tsx`, `_steps/storage-step.test.tsx`,
`_steps/visit/address-form.test.ts`, `_flow/dates.test.ts`, `_flow/format.test.ts` and the
additions to `_flow/summary.test.ts`, with the fake availability of `src/test/visit-fixtures.ts`.

### Step 5 · Review & pay

Part 3.7: `_steps/pay-step.tsx` and `_steps/pay/` (the column `review.tsx`, the card
`price-card.tsx`, the pop-ups `payment-dialogs.tsx`, the shared state `pay-context.tsx`, the checkout
`razorpay.ts`), `_steps/confirmation.tsx` with `pay/calendar.ts`, and `app/book/[bookingId]/confirmed`.
Text: `src/content/booking-pay.ts` (`bookingText.pay`).

| Screen | Figma | What happens |
| --- | --- | --- |
| C5 · Review & pay | 2248:30 | A DRAFT that reaches step 5 is priced at once with `quoteBooking(version)` (that also holds its time slots for 30 minutes). "Your booking details": plan, items and add-ons, pick-up, storage & return, the note, the contact; "Edit" of a step that can be opened. "Price details" shows the API's `priceLines` (label and amount as they are; a free visit says "Free", a discount has a minus) and `totalPaise`: the browser adds nothing up. Under Pay, "Price and time slot held for 29:41", counted down to `quoteExpiresAt`; at 0, or when the API answers `quote-expired`, "This price has expired" with "Update price" (`quoteBooking` again). The terms box (Terms of Use, Refund & Cancellation, Items we can't store, each in a new tab) must be ticked: Pay without it says so under the box and starts nothing |
| C9 · Payment processing | 2251:61 | "Confirming your payment…" with the amount and the Booking ID, a pop-up that cannot be closed |
| C9 · Payment failed | 2251:75 | "Payment didn't go through" with the kind of failure (declined, not approved, connection, other; never Razorpay's own text), "Try again" and "Change method" (both open the checkout, where the method is chosen) and the WhatsApp link once the number is known |
| Cancelled, still waiting, unavailable | (C9 style) | "Payment cancelled" (Try again, Close); "We're still waiting for Razorpay" (Check again); "Online payment isn't available yet" in the card, with Pay disabled |
| C6 · Booking confirmed | 2248:238 | `/book/<id>/confirmed`: the mark, the Booking ID with Copy, pick-up date and slot, address, plan and add-ons, storage and return, "Paid ₹858 · UPI" (the payment's amount and kind of method), what happens next, "Back to home" and "Add to calendar" (an `.ics` file of the pick-up, made in the browser) |

**How a payment goes** (`pay-context.tsx`):

```text
idle ──Pay (terms ticked)──► starting: startPayment, then checkout.js ──► checkout (Razorpay's window)
checkout ──handler(response)──► confirming: verifyPayment(response) (for the screen only), then
          getBooking every 2, 2, 3, 4, 5, then 8 s, for up to 2 minutes
            ├── status CONFIRMED (or later) ──► refresh() ──► the confirmation
            ├── DRAFT / CANCELLED / EXPIRED ──► "isn't waiting for payment any more" (refunded by the API)
            └── 2 minutes without a decision ──► waiting ──Check again──► confirming
checkout ──modal.ondismiss──► cancelled, or failed if payment.failed came first ──Try again──► starting
startPayment errors: payments-unavailable ──► unavailable · payment-in-progress ──► confirming ·
          quote-expired ──► the price expired · others (no network, Razorpay down, 429) beside Pay
```

- **Only the API decides.** Neither the checkout's `handler` nor verify's `{status: "confirmed"}`
  shows C6: only the booking read back as CONFIRMED, which only the signed webhook sets. A failed
  verify (`payment-not-verified`, no network) does not stop the wait either.
- **Razorpay's window stays open after a failure** (it offers another try), so `payment.failed` is
  only remembered; the "didn't go through" pop-up shows once the window is closed, never over it.
- **Twice is safe.** A click while a payment starts, the price is worked out or an Edit is saved
  does nothing; a second `startPayment` gives back the same open order. Opening step 5 while the
  booking has a payment AUTHORIZED or CAPTURED (a reload during the wait) goes straight to
  "Confirming…".
- **Edit** opens the step as it is (no change is sent). A priced booking (AWAITING_PAYMENT) may open
  its earlier steps by address (`screenFor`), unless a payment is on its way; the first change there
  moves it back to DRAFT on the server and releases its price and time slots (the card says so), and
  coming back to step 5 prices it again. Edit shows only for steps that can be opened.
- **Pricing errors** (C9): `slot-full` and the other `slot-*` errors say why, with "Choose another
  time slot" to step 3 (`error.visit` PICKUP) or step 4 (RETURN); `pickup-required` to step 3;
  `booking-changed` loads the booking and prices the new version (at most twice); others offer
  "Try again".
- **The checkout** (`razorpay.ts`): `checkout.js` is added by the page only when Pay is pressed,
  as a `<script src>` element with the page's nonce (read from a script of Next.js; no inline code,
  no handler attributes), once, and again after a failure. The options are exactly `key` (the key
  id from the API; never a secret), `order_id`, `amount` and `currency` from `startPayment`'s answer,
  `name` "Elite Cloak Room", `description` "Booking ECR-…", `prefill: {name}`, the navy `theme`,
  `handler` and `modal.ondismiss`.
- **Tests**: `_steps/pay/pay-step.test.tsx` (pricing on arrival, errors and where they lead, the
  server's lines only, countdown and "Update price", terms, the exact options with a fake
  `window.Razorpay`, verify and the wait, verify "confirmed" alone, cancelled, failed, unavailable,
  payment in progress, double click, Edit), `pay/razorpay.test.ts` (the script, its nonce, retries,
  failure kinds), `pay/calendar.test.ts`, `_steps/confirmation.test.tsx` (the fields, Copy, the top
  bar, later statuses, `noindex`), and the policy in `lib/content-security-policy.test.ts` and
  `proxy.test.ts`.

Differences from the design, and why:

- **Payment method** lists UPI, cards and net banking without radio buttons: the method is chosen in
  Razorpay's window (Standard Checkout), so a choice here would do nothing.
- **"Referral or promo code"** is not shown: the API has no field for a code yet (`features.referral`
  is off, Phase 4). The design's "Early-bird discount: Not applied" row is not shown either: the
  card shows only the API's lines, and the API sends a discount line only when one applies.
- **"Prices include taxes [to confirm]"** shows only once `tax.includedInPrices` is confirmed; "Secure
  payment" stays. The refund days of "Payment didn't go through" show only once
  `cancellation.refundWorkingDays` is confirmed.
- **The contact row** shows the masked number from `/me` and has no Edit (the profile is Phase 4).
  The review also lists the note for the team, with Edit to step 2.
- **A note under "Your booking details"** says that a change releases the price and the time slot.
- **The countdown** ("Price and time slot held for …") and the expired state are not in the design.
- **C6**: "We've sent the details to your WhatsApp and email" and "We'll remind you a day before"
  are not shown, because no messages are sent yet; "Keep your Booking ID handy" and "Be there at your
  slot" instead. "Go to my dashboard" becomes "Back to home" until the dashboard exists (Phase 4);
  "Download invoice" (Phase 4) and "Share your referral code" (`features.referral` off) are hidden.
  The Booking ID pill has a Copy button. The emoji is hidden from screen readers.
- **C9's "still waiting", "cancelled" and "unavailable"** states are not drawn in the design; they use
  the same pop-up (or, for "unavailable", a lavender note in the card).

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

**The staging server** is built with `STAGING=true` (`src/lib/staging.ts`): every page gets
`noindex, nofollow` (the root layout and `pageMetadata`), every answer the header
`X-Robots-Tag: noindex, nofollow` (`next.config.ts`), `/robots.txt` disallows everything and the
sitemap is empty. Any other value than `true`, `false` or empty stops the build. The image for a
server is built by [`Dockerfile`](Dockerfile) (Next.js `standalone` output, the user `node`); see
[deploying staging](../docs/deploy-staging.md).

## Content Security Policy

`src/proxy.ts` sends a strict policy with a new nonce on every page, so only the scripts Next.js
wrote can run; [docs/security.md](../docs/security.md#the-website-today) has the details. This is
why every page is rendered when it is requested (`connection()` in `src/app/layout.tsx`) and the build
lists the pages as `ƒ` (dynamic). `SITE_URL` and `SHOW_COMPONENT_SHEET` are still read when the site
is built: `next.config.ts` writes their values into the build.

Anything from another website, such as a script, a font, an image or an API, is blocked until it is
added to `src/lib/content-security-policy.ts`. The backend API (`NEXT_PUBLIC_API_URL`) is already in
`connect-src`, and Razorpay's Standard Checkout (part 3.7) in `script-src`
(`https://checkout.razorpay.com`) and `frame-src` (`'self' https://api.razorpay.com
https://checkout.razorpay.com`); nothing else was opened for it. If the browser console shows "Refused to load", that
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

Since part 3.8, `src/test/booking-security.test.tsx` walks a whole booking (steps 1–5, the checkout
and C6) against a fake API that keeps the booking, and checks that no request carries a price,
status or owner, that typed HTML is shown as text, that the checkout gets no secret and that only a
booking read as CONFIRMED shows the confirmation; also that no file injects HTML and that the policy
allows exactly Razorpay's two origins. A new booking step or screen belongs in it.

A test that waits for a delay of the page (such as the 0.8 s before the add-ons are saved) should
move fake timers instead of waiting for the real clock: see "a version conflict" in
`booking-flow.test.tsx`. Testing Library advances Vitest's fake timers while it waits only when a
global `jest` with `advanceTimersByTime` exists; that test stubs it.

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
