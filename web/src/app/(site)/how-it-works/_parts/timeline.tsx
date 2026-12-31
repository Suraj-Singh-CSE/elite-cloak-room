import { cn } from "@/lib/cn";

export type TimelineStop = {
  date: string;
  label: string;
  /** Coral dot, for the storage period. Default: navy. */
  highlight?: boolean;
};

/** "A typical timeline": dates joined by a line, the line coral from the pick-up on. */
export function Timeline({ stops }: { stops: readonly TimelineStop[] }) {
  return (
    <ol className="grid grid-cols-2 gap-y-8 md:flex">
      {stops.map((stop, index) => {
        const last = index === stops.length - 1;
        return (
          <li key={stop.label} className="flex min-w-0 flex-1 flex-col gap-3">
            <div aria-hidden="true" className="flex items-center">
              <span
                className={cn(
                  "size-5 shrink-0 rounded-full border-4 border-white",
                  stop.highlight ? "bg-coral" : "bg-navy",
                )}
              />
              {!last && (
                <span
                  className={cn(
                    "hidden h-0.75 flex-1 md:block",
                    index === 0 ? "bg-lavender-line" : "bg-coral",
                  )}
                />
              )}
            </div>
            <p className="text-lead leading-tight font-black text-ink">{stop.date}</p>
            <p className="text-body-md leading-tight font-medium text-muted">{stop.label}</p>
          </li>
        );
      })}
    </ol>
  );
}
