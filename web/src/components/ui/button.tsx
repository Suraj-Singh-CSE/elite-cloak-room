import type { ComponentProps, ReactNode } from "react";
import NextLink from "next/link";
import { AuthAwareLink } from "@/components/auth/auth-aware-link";
import { needsLogin } from "@/lib/auth-links";
import { cn } from "@/lib/cn";
import { linkTarget } from "@/lib/link-target";
import { prefetchFor } from "@/lib/routes";
import { Spinner } from "./spinner";

type ButtonVariant =
  | "primary"
  | "accent"
  | "outline"
  | "outline-accent"
  | "outline-on-navy"
  | "neutral"
  | "danger"
  | "white"
  | "whatsapp";
type ButtonSize = "xl" | "lg" | "md" | "sm";

type ButtonStyleProps = {
  /**
   * Default: primary (navy). Accent is coral, outline-accent a coral outline. Neutral is a quiet grey outline, danger a red
   * outline for actions such as cancelling a booking.
   */
  variant?: ButtonVariant;
  /** Heights: xl 56px (calls to action on public pages), lg 52px (default), md 48px, sm 44px. */
  size?: ButtonSize;
  fullWidth?: boolean;
  /** Icons are sized by the button and hidden from screen readers. */
  leadingIcon?: ReactNode;
  trailingIcon?: ReactNode;
};

export type ButtonProps = ComponentProps<"button"> &
  ButtonStyleProps & {
    /** Shows a spinner and blocks clicks. The width stays the same. */
    loading?: boolean;
    /** Shown beside the spinner, for example "Signing you in…". */
    loadingText?: string;
  };

export type ButtonLinkProps = ComponentProps<typeof NextLink> & ButtonStyleProps;

/*
 * Outlines are 1.5px in the design. Browsers round a 1.5px border down to 1px on standard
 * screens, so it is drawn as a 1px border plus a 0.5px inset ring.
 */
const variantClasses: Record<ButtonVariant, string> = {
  primary: "bg-navy text-white not-disabled:hover:bg-navy-hover",
  accent: "bg-coral text-white not-disabled:hover:bg-coral-hover",
  outline:
    "border border-navy inset-ring-[0.5px] inset-ring-navy text-navy not-disabled:hover:bg-lavender-soft",
  "outline-accent":
    "border border-coral inset-ring-[0.5px] inset-ring-coral text-coral not-disabled:hover:bg-coral-soft",
  "outline-on-navy":
    "border border-navy-line inset-ring-[0.5px] inset-ring-navy-line text-white not-disabled:hover:bg-navy-hover",
  neutral:
    "border border-line inset-ring-[0.5px] inset-ring-line text-navy not-disabled:hover:bg-page",
  danger:
    "border border-error inset-ring-[0.5px] inset-ring-error text-error not-disabled:hover:bg-error-soft",
  white: "border border-line bg-white text-ink not-disabled:hover:bg-page",
  whatsapp: "bg-whatsapp text-white not-disabled:hover:bg-whatsapp-hover",
};

const sizeClasses: Record<ButtonSize, string> = {
  xl: "min-h-14 px-7 text-body",
  lg: "min-h-13 px-6",
  md: "min-h-12 px-5.5 text-body-md",
  sm: "min-h-11 text-body-sm",
};

const gapClasses: Record<ButtonSize, string> = {
  xl: "gap-2.5",
  lg: "gap-2.5",
  md: "gap-2",
  sm: "gap-2",
};

/* The stroke widths give 2px lines at each icon size, as in the design. */
const iconClasses: Record<ButtonSize, string> = {
  xl: "*:size-5 [&>.lucide]:stroke-[2.4]",
  lg: "*:size-5 [&>.lucide]:stroke-[2.4]",
  md: "*:size-4.5 [&>.lucide]:stroke-[2.67]",
  sm: "*:size-4.5 [&>.lucide]:stroke-[2.67]",
};

function buttonClasses(
  { variant = "primary", size = "lg", fullWidth }: ButtonStyleProps,
  className?: string,
) {
  return cn(
    "inline-flex cursor-pointer items-center justify-center rounded-md py-2 text-center leading-tight font-bold transition-colors",
    "not-disabled:active:translate-y-px disabled:cursor-not-allowed",
    // A loading button is disabled too, but it keeps its own colours.
    "disabled:not-aria-busy:border-transparent disabled:not-aria-busy:bg-button-disabled disabled:not-aria-busy:text-on-button-disabled disabled:not-aria-busy:inset-ring-transparent",
    variantClasses[variant],
    sizeClasses[size],
    // Two exceptions in the design: white buttons use 15px text, small outline buttons are wider.
    size === "lg" && (variant === "white" ? "text-body-md" : "text-body"),
    size === "sm" && (variant === "outline" ? "px-5.5" : "px-4.5"),
    fullWidth && "w-full",
    className,
  );
}

function ButtonIcon({ size, children }: { size: ButtonSize; children: ReactNode }) {
  return (
    <span aria-hidden="true" className={cn("flex shrink-0", iconClasses[size])}>
      {children}
    </span>
  );
}

function ButtonLabel({
  size = "lg",
  leadingIcon,
  trailingIcon,
  children,
}: ButtonStyleProps & { children?: ReactNode }) {
  return (
    <>
      {leadingIcon && <ButtonIcon size={size}>{leadingIcon}</ButtonIcon>}
      {children}
      {trailingIcon && <ButtonIcon size={size}>{trailingIcon}</ButtonIcon>}
    </>
  );
}

export function Button({
  variant,
  size = "lg",
  fullWidth,
  leadingIcon,
  trailingIcon,
  loading = false,
  loadingText,
  type = "button",
  disabled,
  className,
  children,
  ...props
}: ButtonProps) {
  const layerClasses = cn(
    "col-start-1 row-start-1 flex items-center justify-center",
    gapClasses[size],
  );

  return (
    <button
      {...props}
      type={type}
      disabled={disabled || loading}
      aria-busy={loading || undefined}
      className={buttonClasses({ variant, size, fullWidth }, className)}
    >
      {/* Both labels share one grid cell, so the button is always as wide as the longer one. */}
      <span className="grid">
        <span
          aria-hidden={(loading && Boolean(loadingText)) || undefined}
          className={cn(layerClasses, loading && "opacity-0")}
        >
          <ButtonLabel size={size} leadingIcon={leadingIcon} trailingIcon={trailingIcon}>
            {children}
          </ButtonLabel>
        </span>
        {(loading || loadingText) && (
          <span
            aria-hidden={!loading || undefined}
            className={cn(
              layerClasses,
              !loading && "invisible",
              variant === "white" && "text-muted",
            )}
          >
            <Spinner className={variant === "white" ? "text-navy" : undefined} />
            {loadingText}
          </span>
        )}
      </span>
    </button>
  );
}

/**
 * A link that looks like a button. Use it to go to a page; use Button to do something. Without
 * `prefetch`, it preloads only pages that are built; see `prefetchFor`. A link to a page that needs a
 * login, such as /book, takes visitors to `/login?next=/book` (see `needsLogin`).
 */
export function ButtonLink({
  variant,
  size = "lg",
  fullWidth,
  leadingIcon,
  trailingIcon,
  className,
  children,
  ...props
}: ButtonLinkProps) {
  // "Book Now" and other pages that need a login go through /login for visitors.
  const LinkComponent = needsLogin(props.href) ? AuthAwareLink : NextLink;
  return (
    <LinkComponent
      {...props}
      prefetch={props.prefetch === undefined ? prefetchFor(props.href) : props.prefetch}
      {...linkTarget(props)}
      className={cn(buttonClasses({ variant, size, fullWidth }, className), gapClasses[size])}
    >
      <ButtonLabel size={size} leadingIcon={leadingIcon} trailingIcon={trailingIcon}>
        {children}
      </ButtonLabel>
    </LinkComponent>
  );
}
