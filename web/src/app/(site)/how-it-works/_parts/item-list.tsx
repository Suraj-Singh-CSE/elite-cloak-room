import { Card } from "@/components/ui/card";
import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";

export type ItemListProps = {
  title: string;
  items: readonly string[];
  /** stored: green ticks. not-stored: red crosses. */
  kind: "stored" | "not-stored";
};

/** "We store" or "We don't store": a card with a ticked or crossed list. */
export function ItemList({ title, items, kind }: ItemListProps) {
  const stored = kind === "stored";

  return (
    <Card flush className="flex flex-col gap-4 p-7">
      <h3 className="text-title-sm leading-tight font-bold text-ink">{title}</h3>
      <ul className="flex flex-col gap-4 text-body leading-tight font-medium text-ink">
        {items.map((item) => (
          <li key={item} className="flex items-center gap-3">
            <span
              aria-hidden="true"
              className={cn(
                "flex size-5.5 shrink-0 items-center justify-center rounded-full",
                stored ? "bg-success-soft text-success" : "bg-error-soft text-error",
              )}
            >
              <Icon name={stored ? "check" : "x"} size={13} />
            </span>
            {item}
          </li>
        ))}
      </ul>
    </Card>
  );
}
