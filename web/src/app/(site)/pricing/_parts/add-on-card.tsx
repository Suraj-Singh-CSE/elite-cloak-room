import { Badge } from "@/components/ui/badge";
import { Card } from "@/components/ui/card";
import { IconTile } from "@/components/ui/icon";
import type { AddOn } from "@/content/pricing";

/** One add-on with its price, as in the "Add-ons" row. */
export function AddOnCard({ addOn, comingSoonLabel }: { addOn: AddOn; comingSoonLabel: string }) {
  return (
    <Card as="li" variant="bordered" className="flex flex-col items-start gap-2.5">
      <IconTile name={addOn.icon} />
      <h3 className="text-body leading-tight font-bold text-ink">{addOn.title}</h3>
      <p className="text-title-sm leading-tight font-black text-coral">{addOn.price}</p>
      <p className="text-label leading-tight text-muted">{addOn.description}</p>
      {!addOn.available && (
        <Badge tone="lavender" size="sm">
          {comingSoonLabel}
        </Badge>
      )}
    </Card>
  );
}
