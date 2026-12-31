import { BrandIcon, brandIconNames } from "@/components/ui/brand-icon";
import { Icon, iconNames, IconTile } from "@/components/ui/icon";
import { GroupTitle } from "./parts";

const gridClasses =
  "grid grid-cols-3 gap-x-2 gap-y-6 text-center sm:grid-cols-6 lg:grid-cols-10 [&>div]:flex [&>div]:flex-col [&>div]:items-center [&>div]:gap-2";
const captionClasses = "text-caption text-muted";

export function Icons() {
  return (
    <>
      <GroupTitle>{"Icon (default: size={24})"}</GroupTitle>
      <div className={gridClasses}>
        {iconNames.map((name) => (
          <div key={name}>
            <Icon name={name} />
            <span className={captionClasses}>{name}</span>
          </div>
        ))}
      </div>

      <GroupTitle>Icon sizes: the lines stay 2px thick</GroupTitle>
      <div className={gridClasses}>
        {[16, 20, 24, 32, 48].map((size) => (
          <div key={size} className="justify-end">
            <Icon name="truck" size={size} />
            <span className={captionClasses}>{`size={${size}}`}</span>
          </div>
        ))}
      </div>

      <GroupTitle>{"BrandIcon (default: size={30})"}</GroupTitle>
      <div className={gridClasses}>
        {brandIconNames.map((name) => (
          <div key={name}>
            <BrandIcon name={name} />
            <span className={captionClasses}>{name}</span>
          </div>
        ))}
      </div>

      <GroupTitle>IconTile</GroupTitle>
      <div className={gridClasses}>
        {(["package", "calendar", "zap", "shield"] as const).map((name) => (
          <div key={name}>
            <IconTile name={name} />
            <span className={captionClasses}>{name}</span>
          </div>
        ))}
      </div>
    </>
  );
}
