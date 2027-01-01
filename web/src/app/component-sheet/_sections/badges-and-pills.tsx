import { Badge, type BadgeProps } from "@/components/ui/badge";
import { Pill } from "@/components/ui/pill";
import { Example, GroupTitle } from "./parts";

const tones: { tone: NonNullable<BadgeProps["tone"]>; text: string }[] = [
  { tone: "lavender", text: "Included" },
  { tone: "success", text: "Paid" },
  { tone: "warning", text: "Pending" },
  { tone: "coral-soft", text: "Your turn" },
  { tone: "neutral", text: "Cancelled" },
  { tone: "navy", text: "Step 3" },
  { tone: "coral", text: "New" },
];

const rowClasses = "flex flex-wrap items-end gap-x-6 gap-y-5";

export function BadgesAndPills() {
  return (
    <>
      <GroupTitle>{'Badge tones (default: tone="lavender", size="sm")'}</GroupTitle>
      <div className={rowClasses}>
        {tones.map(({ tone, text }) => (
          <Example key={tone} caption={`tone="${tone}"`}>
            <Badge tone={tone}>{text}</Badge>
          </Example>
        ))}
      </div>

      <GroupTitle>Badge sizes and dot</GroupTitle>
      <div className={rowClasses}>
        <Example caption={'tone="coral-soft" size="xs"'}>
          <Badge tone="coral-soft" size="xs">
            LIVE
          </Badge>
        </Example>
        <Example caption={'tone="coral" size="plan"'}>
          <Badge tone="coral" size="plan">
            Most popular
          </Badge>
        </Example>
        <Example caption={'size="plan"'}>
          <Badge size="plan">Save 10%</Badge>
        </Example>
        <Example caption={'tone="success" dot'}>
          <Badge tone="success" dot>
            In storage
          </Badge>
        </Example>
        <Example caption={'tone="success" size="status" dot'}>
          <Badge tone="success" size="status" dot>
            In storage
          </Badge>
        </Example>
      </div>

      <GroupTitle>Pill</GroupTitle>
      <div className={rowClasses}>
        <Example caption={'size="sm" (default)'}>
          <Pill>New Delhi</Pill>
        </Example>
        <Example caption={'size="md"'}>
          <Pill size="md">Pick-up</Pill>
        </Example>
      </div>
    </>
  );
}
