import { cn } from "@/lib/cn";
import { Measured } from "./measured";
import { GroupTitle } from "./parts";
import {
  colourGroups,
  containerClasses,
  radiusClasses,
  shadowNames,
  spacingSteps,
  textClasses,
  weightClasses,
} from "./token-names";

const swatchGrid = "grid grid-cols-2 gap-x-4 gap-y-5 sm:grid-cols-4 lg:grid-cols-6";

export function Colours() {
  return colourGroups.map(({ title, names }) => (
    <div key={title}>
      <GroupTitle>{title}</GroupTitle>
      <div className={swatchGrid}>
        {names.map((name) => (
          <Measured
            key={name}
            name={name}
            show="colour"
            behind={name === "line-on-navy" ? "rounded-md bg-navy" : undefined}
            className="h-16 rounded-md outline -outline-offset-1 outline-line"
            style={{ backgroundColor: `var(--color-${name})` }}
          />
        ))}
      </div>
    </div>
  ));
}

export function Typography() {
  return (
    <>
      <GroupTitle>Sizes: size / line height</GroupTitle>
      <div className="flex flex-col gap-5">
        {textClasses.map((name) => (
          <Measured key={name} name={name} show="text" className={name}>
            Safe luggage storage from ₹1,499
          </Measured>
        ))}
      </div>

      <GroupTitle>Weights</GroupTitle>
      <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
        {weightClasses.map(({ name, weight }) => (
          <div key={name}>
            <p className={cn("text-heading-sm", name)}>Lato ₹1,499</p>
            <p className="mt-1.5 text-caption text-muted">
              <span className="font-bold text-ink">{name}</span> {weight}
            </p>
          </div>
        ))}
      </div>
    </>
  );
}

export function SpacingRadiusShadows() {
  return (
    <>
      <GroupTitle>Spacing: p-4, gap-4, mt-4 and so on</GroupTitle>
      <div className="flex flex-wrap items-end gap-x-8 gap-y-5">
        {spacingSteps.map(({ name, className }) => (
          <Measured
            key={name}
            name={name}
            show="width"
            className={cn("h-8 bg-lavender", className)}
          />
        ))}
      </div>

      <GroupTitle>Widest content</GroupTitle>
      <div className="flex flex-col gap-5">
        {containerClasses.map((name) => (
          <Measured
            key={name}
            name={name}
            show="maxWidth"
            className={cn("h-8 bg-lavender", name)}
          />
        ))}
      </div>

      <GroupTitle>Corner radius</GroupTitle>
      <div className={swatchGrid}>
        {radiusClasses.map((name) => (
          <Measured
            key={name}
            name={name}
            show="radius"
            className={cn("h-20 border border-navy bg-lavender-soft", name)}
          />
        ))}
      </div>

      <GroupTitle>Shadows: across, down, blur, spread, colour</GroupTitle>
      <div className="grid gap-x-10 gap-y-12 rounded-2xl bg-page p-6 sm:grid-cols-2 sm:p-10 lg:grid-cols-3">
        {shadowNames.map((name) => (
          <Measured
            key={name}
            name={`shadow-${name}`}
            show="shadow"
            className="mb-8 h-24 rounded-2xl bg-white"
            style={{ boxShadow: `var(--shadow-${name})` }}
          />
        ))}
      </div>
    </>
  );
}
