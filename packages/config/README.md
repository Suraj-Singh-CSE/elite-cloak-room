# Business settings

[`settings.json`](settings.json) is the single place for prices, rules, contact
details and feature switches. It is the only file you need to edit to change
one of them.

- Everything in the file is public: visitors can see it. Passwords and keys go
  in `.env`, never here.
- The website only **displays** prices from this file. The backend reads
  the same file and will work out the amount that is charged. Build it again
  after a change.

## Change a price

1. Open `settings.json` and find the price, for example `pricePaise` under
   `plans` and `basic`.
2. Write the new amount in **paise**: the price in rupees × 100, without
   quotes, commas or a decimal point. ₹559 is `55900` and ₹1,499 is `149900`.
3. Save the file and run the checker from the root of the repository:

   ```bash
   npm run check:config
   ```

   It prints every amount in rupees, so that you can see the new price. If
   something is wrong, it says where and what to write instead.
4. Restart `npm run dev`, or build again, and look at the website.
5. Update the expected amounts in [`pricing-cases.json`](pricing-cases.json),
   the test vectors of the price shared by the backend and the website, and
   run `npm test` and the backend tests. They fail until the cases match the
   new price, on purpose: both sides must agree on it.

Other values work the same way. Editors such as VS Code explain a value when
you point at its name, and underline mistakes.

## Values that are not confirmed

The prices and rules come from the design, which uses samples. The
`unconfirmed` list at the end of the file has every value the client still has
to confirm, with the question to ask. It must be empty before launch.

- `null` means that nobody knows the value yet. We never fill in a made-up
  number.
- A path such as `contact.phone` points to one value. A group such as
  `plans.basic` covers everything in it. An entry of a list is found by its
  `id`, for example `locations.lpu`.
- An unconfirmed phone number or email address is shown on the website as plain
  text, without a link.

To confirm a value:

1. Write the real value. Phone numbers look like `"+91 98765 43210"`.
2. Delete its line from `unconfirmed`. If it was the last line, also delete the
   comma at the end of the line before it.
3. Run `npm run check:config`.

If the client confirms only part of a group, replace the group's line with one
line for each value that is still open. The social media pages may stay `null`
without being listed.

## Switch a feature on

Change `false` to `true` under `features` and run the checker. It refuses a
feature while a value it needs is unconfirmed.

| Feature | What it shows | Needs |
| --- | --- | --- |
| `groupBooking` | Group plan and invitations for roommates | `plans.group`, `plans.basic.includes` |
| `customPlan` | Custom plan, paid per item | `itemPrices` |
| `packing` | Packing service | `packing.pricePaise` |
| `sameDay` | Same-day pick-up and drop-off | `visits.sameDayPaise` |
| `earlyBird` | Discount for booking early | `discounts.earlyBird` |
| `referral` | Referral codes and the Refer & earn page | `discounts.referral` |
| `onlinePayment` | Paying with Razorpay | `cancellation`, `tax` |
| `googleLogin` | Continue with Google | |

All of them are off because none is built yet, and nothing reads the switches
so far. Each feature's own part connects its switch. While building one, you can
switch it on on your own computer: the website still runs, and only the checker
and the tests complain.

## For developers

```ts
import { formatRupees, isConfirmed, settings } from "@elite-cloak-room/config";

formatRupees(settings.plans.basic.pricePaise); // "₹559"
isConfirmed("contact.phone"); // false
```

- Use `settings` in server components only and pass the few values a client
  component needs as props. Otherwise the whole file is sent to the browser. In
  a client component, import `formatRupees` from
  `@elite-cloak-room/config/money`.
- The package has no build step. Next.js compiles the TypeScript itself.

| File | Contents |
| --- | --- |
| `settings.json` | The values |
| `settings.schema.json` | Which names and values are allowed, with an explanation of each |
| `src` | What the website imports. `settings.types.ts` is generated |
| `scripts/check-shape.ts` | Compares the file with the schema and words the messages |
| `scripts/check-rules.ts` | Rules between values, and what each feature needs |
| `scripts/types-from-schema.ts` | Writes the TypeScript types |

To add a setting, add it to the schema and to `settings.json`, then run
`npm run types:config`. A test fails if the types and the schema differ.
Change `BusinessSettings.java` in the backend too; its tests fail until it
matches. A new feature also needs an entry in `featureNeeds` in
`check-rules.ts`; TypeScript reports it if it is missing.

To check another copy of the file: `npm run check:config path/to/copy.json`.
