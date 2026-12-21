import localFont from "next/font/local";

// Lato 2.0, self-hosted. The Google Fonts release has no 500, 600 or 800 weight.
export const lato = localFont({
  src: [
    { path: "./lato-light.woff2", weight: "300", style: "normal" },
    { path: "./lato-regular.woff2", weight: "400", style: "normal" },
    { path: "./lato-medium.woff2", weight: "500", style: "normal" },
    { path: "./lato-semibold.woff2", weight: "600", style: "normal" },
    { path: "./lato-bold.woff2", weight: "700", style: "normal" },
    { path: "./lato-heavy.woff2", weight: "800", style: "normal" },
    { path: "./lato-black.woff2", weight: "900", style: "normal" },
  ],
  // These files place text about 8% of its size higher in the line than Lato does in Figma.
  // The overrides use Figma's values, so text lines up with the design.
  declarations: [
    { prop: "ascent-override", value: "98.7%" },
    { prop: "descent-override", value: "21.3%" },
    { prop: "line-gap-override", value: "0%" },
  ],
  variable: "--font-lato",
  display: "swap",
  fallback: ["system-ui", "sans-serif"],
  // Preloading would fetch all seven files (about 180 KB each) on every page.
  // Without it, the browser downloads only the weights a page uses.
  preload: false,
});
