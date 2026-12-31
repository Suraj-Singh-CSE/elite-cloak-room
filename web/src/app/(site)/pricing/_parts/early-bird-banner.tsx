import { Badge } from "@/components/ui/badge";
import { Icon } from "@/components/ui/icon";

export type EarlyBirdBannerProps = {
  text: string;
  /** false while the early-bird discount is switched off: a "Coming soon" tag is added. */
  available: boolean;
  comingSoonLabel: string;
};

/** Coral strip above the plans that announces the early-bird discount. */
export function EarlyBirdBanner({ text, available, comingSoonLabel }: EarlyBirdBannerProps) {
  return (
    <p className="flex flex-wrap items-center justify-center gap-x-3 gap-y-2 rounded-lg bg-coral-soft px-4 py-3.5 text-center text-body leading-5 font-bold text-coral">
      <Icon name="clock" />
      <span>{text}</span>
      {!available && (
        <Badge tone="coral" size="sm">
          {comingSoonLabel}
        </Badge>
      )}
    </p>
  );
}
