import { Button, ButtonLink, type ButtonProps } from "@/components/ui/button";
import { Icon } from "@/components/ui/icon";
import { Example, GroupTitle } from "./parts";

const sizes = ["lg", "md", "sm"] as const;

const variants: { variant: NonNullable<ButtonProps["variant"]>; text: string }[] = [
  { variant: "primary", text: "Continue" },
  { variant: "accent", text: "Book Now" },
  { variant: "outline", text: "Login / Sign up" },
  { variant: "neutral", text: "Not now" },
  { variant: "danger", text: "Cancel booking" },
  { variant: "white", text: "Continue with Google" },
  { variant: "whatsapp", text: "Share on WhatsApp" },
];

const rowClasses = "flex flex-wrap items-end gap-x-6 gap-y-5";

export function Buttons() {
  return (
    <>
      <GroupTitle>{'Variants and sizes (default: variant="primary", size="lg")'}</GroupTitle>
      <div className="flex flex-col gap-7">
        {variants.map(({ variant, text }) => (
          <div key={variant} className={rowClasses}>
            {sizes.map((size) => (
              <Example key={size} caption={`variant="${variant}" size="${size}"`}>
                <Button variant={variant} size={size}>
                  {text}
                </Button>
              </Example>
            ))}
          </div>
        ))}
      </div>

      <GroupTitle>Extra large, for calls to action on public pages</GroupTitle>
      <div className={rowClasses}>
        <Example caption={'variant="accent" size="xl"'}>
          <Button variant="accent" size="xl">
            Book Now
          </Button>
        </Example>
        <Example caption={'variant="outline" size="xl"'}>
          <Button variant="outline" size="xl">
            See how it works
          </Button>
        </Example>
        <Example caption={'variant="outline-accent" size="xl"'}>
          <Button variant="outline-accent" size="xl">
            Book a pick-up
          </Button>
        </Example>
      </div>

      <GroupTitle>On navy</GroupTitle>
      <div className={`${rowClasses} rounded-3xl bg-navy p-6 sm:p-9`}>
        {sizes.map((size) => (
          <Example key={size} onNavy caption={`variant="outline-on-navy" size="${size}"`}>
            <Button variant="outline-on-navy" size={size}>
              Extend storage
            </Button>
          </Example>
        ))}
        <Example onNavy caption={'variant="outline-on-navy" size="md" disabled'}>
          <Button variant="outline-on-navy" size="md" disabled>
            Extend storage
          </Button>
        </Example>
      </div>

      <GroupTitle>With icons</GroupTitle>
      <div className={rowClasses}>
        <Example caption={'variant="whatsapp" leadingIcon'}>
          <Button variant="whatsapp" leadingIcon={<Icon name="message" />}>
            Share on WhatsApp
          </Button>
        </Example>
        <Example caption={'variant="outline" leadingIcon'}>
          <Button variant="outline" leadingIcon={<Icon name="copy" />}>
            Copy link
          </Button>
        </Example>
        <Example caption={'variant="outline" size="md" leadingIcon'}>
          <Button variant="outline" size="md" leadingIcon={<Icon name="plus" />}>
            New booking
          </Button>
        </Example>
        <Example caption={'size="sm" trailingIcon'}>
          <Button size="sm" trailingIcon={<Icon name="chevron-right" />}>
            View request
          </Button>
        </Example>
      </div>

      <GroupTitle>Disabled and loading</GroupTitle>
      <div className={rowClasses}>
        <Example caption="disabled">
          <Button disabled>Continue</Button>
        </Example>
        <Example caption={'variant="outline" disabled'}>
          <Button variant="outline" disabled>
            Build my plan
          </Button>
        </Example>
        <Example caption="loading">
          <Button loading>Continue</Button>
        </Example>
        <Example caption={'variant="accent" loading loadingText="Paying…"'}>
          <Button variant="accent" loading loadingText="Paying…">
            Pay ₹1,499
          </Button>
        </Example>
        <Example caption={'variant="white" loading loadingText="Signing you in…"'}>
          <Button variant="white" loading loadingText="Signing you in…">
            Continue with Google
          </Button>
        </Example>
      </div>

      <GroupTitle>Full width, in a 420px form</GroupTitle>
      <div className="flex max-w-form flex-col gap-5">
        <Example caption="fullWidth">
          <Button fullWidth>Login</Button>
        </Example>
        <Example caption={'variant="white" fullWidth'}>
          <Button variant="white" fullWidth>
            Continue with Google
          </Button>
        </Example>
      </div>

      <GroupTitle>ButtonLink</GroupTitle>
      <div className={rowClasses}>
        <Example caption={'ButtonLink variant="accent" href="#buttons"'}>
          <ButtonLink href="#buttons" variant="accent">
            Choose Basic
          </ButtonLink>
        </Example>
        <Example caption={'ButtonLink variant="outline" href="https://…" (opens a new tab)'}>
          <ButtonLink href="https://example.com" variant="outline">
            Another website
          </ButtonLink>
        </Example>
      </div>
    </>
  );
}
