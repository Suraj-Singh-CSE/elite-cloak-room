import Image from "next/image";
import { Icon } from "@/components/ui/icon";

/*
 * Small pictures drawn as vectors in Figma and exported to public/illustrations. They are
 * decorative: the text beside them says the same.
 */

export function TruckFastIcon() {
  return (
    <Image src="/illustrations/landing-truck-fast.svg" alt="" width={32} height={32} unoptimized />
  );
}

export function BagIcon() {
  return <Image src="/illustrations/landing-bag.svg" alt="" width={25} height={27} unoptimized />;
}

/** Figma uses a raster icon here (node 2081:1501); Lucide's warehouse is the closest vector. */
export function WarehouseIcon() {
  return <Icon name="warehouse" size={32} />;
}

/**
 * The truck on two overlapping circles, beside the "Services" and "Operation" headings. The SVG has
 * 60px of room around the 192 × 204 group for its shadows, so it is moved back by that much.
 */
export function TruckBadge({ raised = false }: { raised?: boolean }) {
  return (
    <span aria-hidden="true" className="relative block h-51 w-48 shrink-0">
      <Image
        src={
          raised
            ? "/illustrations/landing-truck-badge-raised.svg"
            : "/illustrations/landing-truck-badge.svg"
        }
        alt=""
        width={312}
        height={344}
        unoptimized
        className="absolute -top-15 -left-15 max-w-none"
      />
    </span>
  );
}
