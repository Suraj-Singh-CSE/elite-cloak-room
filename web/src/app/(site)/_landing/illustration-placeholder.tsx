import { cn } from "@/lib/cn";

export type IllustrationPlaceholderProps = {
  /** What the picture will show. It is visible on the box and read by screen readers. */
  label: string;
  className?: string;
};

/**
 * A neutral box in place of an illustration that is a raster image in Figma. Those images are not
 * in the repository because their licence is unknown. Give the box its size with `className`.
 */
export function IllustrationPlaceholder({ label, className }: IllustrationPlaceholderProps) {
  return (
    <div
      role="img"
      aria-label={label}
      className={cn(
        "flex items-center justify-center rounded-4xl border border-dashed border-lavender bg-lavender-soft p-6 text-center text-body-sm text-muted",
        className,
      )}
    >
      <span aria-hidden="true">{label}</span>
    </div>
  );
}
