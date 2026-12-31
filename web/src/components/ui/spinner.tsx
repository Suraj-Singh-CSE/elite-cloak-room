import { cn } from "@/lib/cn";

/** Decorative: whatever shows it must also say in text or with aria-busy that it is loading. */
export function Spinner({ className }: { className?: string }) {
  return (
    <svg
      viewBox="0 0 20 20"
      fill="none"
      stroke="currentColor"
      strokeWidth="2.5"
      strokeLinecap="round"
      aria-hidden="true"
      className={cn("size-5 shrink-0 animate-spin motion-reduce:animate-none", className)}
    >
      <circle cx="10" cy="10" r="8" opacity="0.2" />
      <path d="M10 2a8 8 0 0 1 8 8" />
    </svg>
  );
}
