import { Badge } from "@/components/ui/badge";
import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";

export type CampusCardProps = {
  /** From settings.locations: name and state, such as "LPU Campus, Punjab". */
  name: string;
  /** Such as "Pick-up & drop-off across campus". */
  description: string;
  /** From settings.locations. A live campus gets a coral "LIVE" tag. */
  status: "live" | "coming-soon";
  className?: string;
};

/** A campus where the service runs, as in the "Our Presence" section. */
export function CampusCard({ name, description, status, className }: CampusCardProps) {
  const live = status === "live";

  return (
    <div
      className={cn(
        "flex items-center gap-4 rounded-xl bg-white py-4 pr-5 pl-4 shadow-card",
        className,
      )}
    >
      <span
        className={cn(
          "flex shrink-0 rounded-md p-3",
          live ? "bg-coral text-white" : "bg-lavender-soft text-navy",
        )}
      >
        <Icon name="truck" size={22} />
      </span>
      <div className="flex min-w-0 flex-col gap-1">
        <p className="flex flex-wrap items-center gap-x-2.5 gap-y-1">
          <span className="text-body-lg leading-tight font-bold text-navy">{name}</span>
          <Badge tone={live ? "coral-soft" : "lavender"} size="xs">
            {live ? "LIVE" : "SOON"}
          </Badge>
        </p>
        <p className="text-body-sm leading-tight text-muted">{description}</p>
      </div>
    </div>
  );
}
