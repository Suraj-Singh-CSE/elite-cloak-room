"use client";

import { useId, useRef, useState, type KeyboardEvent } from "react";
import { FaqAccordion } from "@/components/sections/faq-accordion";
import { cn } from "@/lib/cn";
import type { FaqTopic } from "@/content/how-it-works";

export type FaqTopicsProps = {
  topics: readonly FaqTopic[];
  /** Name of the row of topics, for screen readers. */
  label: string;
};

/**
 * Topic tabs above the questions. The arrow keys, Home and End move between topics, as in the
 * WAI-ARIA tabs pattern; a topic opens with its first question open.
 */
export function FaqTopics({ topics, label }: FaqTopicsProps) {
  const baseId = useId();
  const [selected, setSelected] = useState(topics[0]?.id);
  const tabs = useRef<(HTMLButtonElement | null)[]>([]);
  const topic = topics.find((candidate) => candidate.id === selected) ?? topics[0];

  function onKeyDown(event: KeyboardEvent<HTMLButtonElement>, index: number) {
    const last = topics.length - 1;
    const target = {
      ArrowRight: index === last ? 0 : index + 1,
      ArrowLeft: index === 0 ? last : index - 1,
      Home: 0,
      End: last,
    }[event.key];
    if (target === undefined) return;
    event.preventDefault();
    setSelected(topics[target]!.id);
    tabs.current[target]?.focus();
  }

  if (!topic) return null;

  return (
    <div className="flex flex-col gap-8">
      <div role="tablist" aria-label={label} className="flex flex-wrap gap-2.5">
        {topics.map((item, index) => {
          const active = item.id === topic.id;
          return (
            <button
              key={item.id}
              ref={(element) => {
                tabs.current[index] = element;
              }}
              type="button"
              role="tab"
              id={`${baseId}-${item.id}-tab`}
              aria-selected={active}
              aria-controls={`${baseId}-panel`}
              tabIndex={active ? 0 : -1}
              onClick={() => setSelected(item.id)}
              onKeyDown={(event) => onKeyDown(event, index)}
              className={cn(
                "inline-flex h-9.75 cursor-pointer items-center rounded-full border px-4.5 text-body-sm font-bold whitespace-nowrap",
                active
                  ? "border-navy bg-navy text-white"
                  : "border-line bg-white text-navy hover:bg-page",
              )}
            >
              {item.label}
            </button>
          );
        })}
      </div>
      <div role="tabpanel" id={`${baseId}-panel`} aria-labelledby={`${baseId}-${topic.id}-tab`}>
        <FaqAccordion key={topic.id} items={topic.items} defaultOpen={[topic.items[0]?.id ?? ""]} />
      </div>
    </div>
  );
}
