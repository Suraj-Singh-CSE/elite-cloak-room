import { cn } from "@/lib/cn";

export type IllustrationPlaceholderProps = {
  /** Visible label, such as "Illustration". */
  label: string;
  /** What the illustration will show; read out as its alt text. */
  description: string;
  /** wide: 470 × 313 pixels, square: 330 × 330 pixels, as in the design. */
  shape: "wide" | "square";
};

/**
 * Neutral box in place of an illustration whose licence is not known yet. It has the size of the
 * picture in the design, so the layout does not move when the artwork arrives.
 */
export function IllustrationPlaceholder({
  label,
  description,
  shape,
}: IllustrationPlaceholderProps) {
  return (
    <div
      role="img"
      aria-label={description}
      className={cn(
        "flex items-center justify-center rounded-2xl border border-dashed border-lavender bg-white p-4 text-center text-body-sm text-muted",
        shape === "wide"
          ? "aspect-[470/313] max-h-full w-full max-w-117.5"
          : "aspect-square h-full max-h-82.5",
      )}
    >
      <span aria-hidden="true">{label}</span>
    </div>
  );
}
