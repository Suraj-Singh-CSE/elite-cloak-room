import { cn } from "@/lib/cn";

/*
 * "4 [suitcase] 4" from the "07 · 404" screen in Figma, drawn at its size there (360 × 170). The
 * numbers are Lato Bold text placed on Figma's baseline; the wheels are cut off at the bottom edge,
 * as in the design. It is decorative: the page's heading says what happened.
 */
export function NotFoundIllustration({ className }: { className?: string }) {
  return (
    <svg
      aria-hidden="true"
      focusable="false"
      width="360"
      height="170"
      viewBox="0 0 360 170"
      className={cn("h-auto max-w-full overflow-hidden font-sans font-bold", className)}
    >
      <text x="49.5" y="147.8" fontSize="170" textAnchor="middle" className="fill-navy">
        4
      </text>

      {/* Handle, body, light stripe and wheels of the suitcase. */}
      <rect
        x="156"
        y="22"
        width="44"
        height="28"
        rx="8"
        strokeWidth="8"
        className="fill-none stroke-coral"
      />
      <rect x="118" y="42" width="120" height="120" rx="18" className="fill-coral" />
      <rect x="118" y="84" width="120" height="10" opacity="0.35" className="fill-white" />
      <circle cx="148" cy="168" r="9" className="fill-navy" />
      <circle cx="208" cy="168" r="9" className="fill-navy" />
      <text x="178" y="129.4" fontSize="44" textAnchor="middle" className="fill-white">
        ?
      </text>

      <text x="307.5" y="147.8" fontSize="170" textAnchor="middle" className="fill-navy">
        4
      </text>
    </svg>
  );
}
