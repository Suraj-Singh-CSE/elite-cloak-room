"use client";

import { useId, useRef, useState, type KeyboardEvent, type ReactNode } from "react";
import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";

export type FaqItem = {
  /** Stable and unique in the list, such as "when-do-i-pay". */
  id: string;
  question: string;
  answer: ReactNode;
};

export type FaqAccordionProps = {
  items: readonly FaqItem[];
  /** Let several answers be open at once. Default: false, so opening one closes the other. */
  allowMultiple?: boolean;
  /** Ids of the items that are open at first. */
  defaultOpen?: readonly string[];
  /**
   * The background of the section around the list. Closed questions get the other one, so they
   * stand out: page grey on white (default), white on page grey.
   */
  background?: "white" | "page";
  /** Level of the heading around each question. Default: h3, for a list under a section's h2. */
  headingLevel?: "h2" | "h3" | "h4";
  className?: string;
};

/**
 * Questions that open to show their answer. Each question is a button in a heading; Enter or Space
 * opens it, and the arrow keys, Home and End move between questions.
 */
export function FaqAccordion({
  items,
  allowMultiple = false,
  defaultOpen = [],
  background = "white",
  headingLevel: Heading = "h3",
  className,
}: FaqAccordionProps) {
  const baseId = useId();
  const [openIds, setOpenIds] = useState<readonly string[]>(() =>
    allowMultiple ? defaultOpen : defaultOpen.slice(0, 1),
  );
  const buttons = useRef<(HTMLButtonElement | null)[]>([]);

  function toggle(id: string) {
    setOpenIds((current) => {
      if (current.includes(id)) return current.filter((openId) => openId !== id);
      return allowMultiple ? [...current, id] : [id];
    });
  }

  function moveFocus(event: KeyboardEvent<HTMLButtonElement>, index: number) {
    const last = items.length - 1;
    const target = {
      ArrowDown: index === last ? 0 : index + 1,
      ArrowUp: index === 0 ? last : index - 1,
      Home: 0,
      End: last,
    }[event.key];
    if (target === undefined) return;
    event.preventDefault();
    buttons.current[target]?.focus();
  }

  return (
    <div className={cn("flex flex-col gap-3", className)}>
      {items.map((item, index) => {
        const isOpen = openIds.includes(item.id);
        const buttonId = `${baseId}-${item.id}-question`;
        const panelId = `${baseId}-${item.id}-answer`;

        return (
          <div
            key={item.id}
            className={cn(
              "rounded-xl border",
              isOpen
                ? "border-navy bg-white inset-ring-[0.5px] inset-ring-navy"
                : cn("border-transparent", background === "white" ? "bg-page" : "bg-white"),
            )}
          >
            <Heading className="text-body font-bold text-ink">
              <button
                ref={(element) => {
                  buttons.current[index] = element;
                }}
                type="button"
                id={buttonId}
                aria-expanded={isOpen}
                aria-controls={panelId}
                onClick={() => toggle(item.id)}
                onKeyDown={(event) => moveFocus(event, index)}
                className="flex w-full cursor-pointer items-center justify-between gap-4 rounded-xl px-5 py-5 text-left sm:px-6"
              >
                {item.question}
                <Icon
                  name={isOpen ? "minus" : "plus"}
                  size={22}
                  className={isOpen ? "text-coral" : "text-navy"}
                />
              </button>
            </Heading>
            <div
              id={panelId}
              role="region"
              aria-labelledby={buttonId}
              hidden={!isOpen}
              className="-mt-2.5 px-5 pb-5 text-body-md text-muted sm:px-6 [&_p+p]:mt-2"
            >
              {item.answer}
            </div>
          </div>
        );
      })}
    </div>
  );
}
