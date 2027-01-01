/*
 * The design tokens shown on the sheet. tokens.test.tsx fails when this list and
 * src/styles/tokens.css do not have the same names.
 */

export const colourGroups = [
  {
    title: "Brand",
    names: [
      "navy",
      "navy-hover",
      "navy-line",
      "coral",
      "coral-hover",
      "coral-soft",
      "lavender",
      "lavender-soft",
      "lavender-line",
      "lavender-faint",
      "plum",
    ],
  },
  { title: "Backgrounds", names: ["white", "page", "subtle", "page-lavender", "panel", "overlay"] },
  {
    title: "Text on light backgrounds",
    names: ["ink", "ink-light", "muted", "faint", "disabled"],
  },
  { title: "Disabled buttons", names: ["button-disabled", "on-button-disabled"] },
  { title: "Text on navy", names: ["on-navy", "on-navy-muted"] },
  { title: "Lines", names: ["divider", "line", "line-strong", "line-on-navy"] },
  {
    title: "Status",
    names: [
      "success",
      "success-soft",
      "success-line",
      "success-strong",
      "warning",
      "warning-soft",
      "error",
      "error-soft",
      "error-strong",
      "success-on-dark",
    ],
  },
  {
    title: "Other companies’ logos",
    names: ["brand-icon-end", "whatsapp", "whatsapp-hover"],
  },
];

/* Written as full class names, because Tailwind only creates classes it finds in the code. */

export const textClasses = [
  "text-micro",
  "text-tiny",
  "text-caption",
  "text-label",
  "text-body-sm",
  "text-body-md",
  "text-body",
  "text-body-lg",
  "text-lead",
  "text-title-sm",
  "text-title",
  "text-title-lg",
  "text-heading-xs",
  "text-heading-sm",
  "text-heading",
  "text-heading-lg",
  "text-heading-xl",
  "text-display-sm",
  "text-display",
  "text-hero",
];

export const weightClasses = [
  { name: "font-light", weight: 300 },
  { name: "font-normal", weight: 400 },
  { name: "font-medium", weight: 500 },
  { name: "font-semibold", weight: 600 },
  { name: "font-bold", weight: 700 },
  { name: "font-extrabold", weight: 800 },
  { name: "font-black", weight: 900 },
];

/** Steps of 4px that the design uses most, then the two named sizes. */
export const spacingSteps = [
  { name: "1", className: "w-1" },
  { name: "2", className: "w-2" },
  { name: "2.5", className: "w-2.5" },
  { name: "3", className: "w-3" },
  { name: "4", className: "w-4" },
  { name: "5", className: "w-5" },
  { name: "6", className: "w-6" },
  { name: "8", className: "w-8" },
  { name: "10", className: "w-10" },
  { name: "gutter", className: "w-gutter" },
  { name: "section", className: "w-section" },
];

export const containerClasses = ["max-w-form", "max-w-site"];

export const radiusClasses = [
  "rounded-xs",
  "rounded-sm",
  "rounded-md",
  "rounded-lg",
  "rounded-xl",
  "rounded-option",
  "rounded-2xl",
  "rounded-3xl",
  "rounded-4xl",
];

export const shadowNames = ["control", "card", "menu", "raised", "feature", "popup", "modal"];
