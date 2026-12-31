import { Card, type CardProps } from "@/components/ui/card";
import { Example } from "./parts";

const variants: { variant: NonNullable<CardProps["variant"]>; use: string }[] = [
  { variant: "elevated", use: "Main content, such as plans and booking steps." },
  { variant: "bordered", use: "Small items in a list, such as add-ons." },
  { variant: "lavender", use: "Tips and offers." },
  { variant: "navy", use: "The current booking and calls to action." },
];

export function Cards() {
  return (
    <div className="mt-6 grid items-start gap-6 rounded-2xl bg-page p-4 sm:grid-cols-2 sm:p-8">
      {variants.map(({ variant, use }) => (
        <Example
          key={variant}
          caption={`variant="${variant}"${variant === "elevated" ? " (default)" : ""}`}
        >
          <Card variant={variant}>
            <p className="text-lead font-bold">Basic Plan</p>
            <p className="mt-1 text-body-sm">{use}</p>
          </Card>
        </Example>
      ))}
      <Example caption={'variant="bordered" flush (no inner spacing)'}>
        <Card variant="bordered" flush>
          <p className="px-5 py-3 text-body-sm">For rows with a line</p>
          <p className="border-t border-line px-5 py-3 text-body-sm">that reaches both edges.</p>
        </Card>
      </Example>
    </div>
  );
}
