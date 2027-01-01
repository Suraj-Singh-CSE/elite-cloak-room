import {
  ArrowLeft,
  Bell,
  Box,
  Calendar,
  Camera,
  Check,
  ChevronDown,
  ChevronRight,
  CircleAlert,
  CircleCheck,
  CirclePlus,
  CircleQuestionMark,
  CircleX,
  Clock,
  Copy,
  Eye,
  EyeOff,
  Gift,
  House,
  Lock,
  LogOut,
  Mail,
  MapPin,
  Menu,
  MessageCircle,
  Minus,
  Phone,
  Plus,
  QrCode,
  Receipt,
  Search,
  Share2,
  Shield,
  ShieldCheck,
  Star,
  Truck,
  User,
  Users,
  Warehouse,
  X,
  Zap,
  type LucideIcon,
  type LucideProps,
} from "lucide-react";
import { cn } from "@/lib/cn";

/* The names are the ones in Figma. Some differ from Lucide's own names. */
const icons = {
  "arrow-left": ArrowLeft,
  bell: Bell,
  calendar: Calendar,
  camera: Camera,
  check: Check,
  "chevron-down": ChevronDown,
  "chevron-right": ChevronRight,
  "circle-alert": CircleAlert,
  "circle-check": CircleCheck,
  "circle-x": CircleX,
  clock: Clock,
  copy: Copy,
  eye: Eye,
  "eye-off": EyeOff,
  gift: Gift,
  help: CircleQuestionMark,
  home: House,
  lock: Lock,
  "log-out": LogOut,
  mail: Mail,
  "map-pin": MapPin,
  menu: Menu,
  message: MessageCircle,
  minus: Minus,
  package: Box, // Lucide's own "package" has an extra line for the tape.
  phone: Phone,
  plus: Plus,
  "plus-circle": CirclePlus,
  qr: QrCode,
  receipt: Receipt,
  search: Search,
  share: Share2,
  shield: ShieldCheck,
  "shield-outline": Shield,
  star: Star,
  truck: Truck,
  user: User,
  users: Users,
  warehouse: Warehouse,
  x: X,
  zap: Zap,
} satisfies Record<string, LucideIcon>;

export type IconName = keyof typeof icons;

export const iconNames = Object.keys(icons) as IconName[];

export type IconProps = Omit<LucideProps, "size" | "strokeWidth" | "absoluteStrokeWidth"> & {
  name: IconName;
  /** Width and height in pixels. Default: 24. Lines are 2px thick at every size. */
  size?: number;
  /** Text for screen readers. Leave it out when there is text beside the icon. */
  label?: string;
};

export function Icon({ name, size = 24, label, className, ...props }: IconProps) {
  const LucideIcon = icons[name];
  return (
    <LucideIcon
      {...props}
      {...(label ? { role: "img", "aria-label": label } : { "aria-hidden": true })}
      size={size}
      absoluteStrokeWidth
      className={cn("shrink-0", className)}
    />
  );
}

/** Icon on a light lavender square, as on the add-on cards. */
export function IconTile({ name, className }: { name: IconName; className?: string }) {
  return (
    <span
      className={cn(
        "inline-flex size-10.5 shrink-0 items-center justify-center rounded-md bg-lavender-soft text-navy",
        className,
      )}
    >
      <Icon name={name} size={22} />
    </span>
  );
}
