/**
 * The design's raster illustrations, exported from Figma at twice their size and converted to WebP
 * (public/illustrations). They are used with the owner's confirmation that the site may use them.
 * `width` and `height` are the size in the design, in CSS pixels; the files have twice as many.
 *
 * The files are small already (20–65 KB), so next/image serves them as they are (`unoptimized`):
 * the server does no image work and writes no cache, which the Docker image could not do anyway,
 * because its files belong to root and it runs as the user node.
 */
export type Illustration = { src: string; width: number; height: number };

export const illustrations = {
  /** Figma 2081:1477, the home page's hero. */
  landingHero: { src: "/illustrations/landing-hero.webp", width: 700, height: 594 },
  /** Figma 2120:29, step "Book". */
  stepBook: { src: "/illustrations/step-book.webp", width: 600, height: 400 },
  /** Figma 2117:43, step "Pick-up". */
  stepPickUp: { src: "/illustrations/step-pick-up.webp", width: 601, height: 400 },
  /** Figma 2117:45, step "Store". */
  stepStore: { src: "/illustrations/step-store.webp", width: 400, height: 400 },
  /** Figma 2117:59, step "Drop-off". */
  stepDropOff: { src: "/illustrations/step-drop-off.webp", width: 400, height: 400 },
  /** Figma 2215:416, the sign-up screens' grey side, without the white strip at its left edge. */
  accountSignUp: { src: "/illustrations/account-sign-up.webp", width: 710, height: 702 },
  /** Figma 2215:526, the login screens' grey side, without the white strip at its right edge. */
  accountLogin: { src: "/illustrations/account-login.webp", width: 714, height: 524 },
} as const satisfies Record<string, Illustration>;

/** The pictures of the four steps, by step id, for the home page and "How it works". */
export const stepIllustrations = {
  book: illustrations.stepBook,
  "pick-up": illustrations.stepPickUp,
  store: illustrations.stepStore,
  "drop-off": illustrations.stepDropOff,
} as const satisfies Record<string, Illustration>;
