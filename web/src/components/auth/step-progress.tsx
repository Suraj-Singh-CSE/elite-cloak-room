import { cn } from "@/lib/cn";

/** "Step 1 of 3" with one bar per step, coral up to the current one (D-B1). */
export function StepProgress({
  step,
  of,
  label,
  className,
}: {
  step: number;
  of: number;
  /** "Step 1 of 3" */
  label: string;
  className?: string;
}) {
  return (
    <div className={cn("flex flex-col gap-2", className)}>
      <p className="text-label leading-tight font-bold text-coral">{label}</p>
      <div aria-hidden="true" className="flex gap-1.5">
        {Array.from({ length: of }, (_, index) => (
          <span
            key={index}
            className={cn("h-1 w-11 rounded-full", index < step ? "bg-coral" : "bg-lavender-line")}
          />
        ))}
      </div>
    </div>
  );
}
