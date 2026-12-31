import type { ReactNode } from "react";
import { Link } from "@/components/ui/link";
import type { MarkdownBlock, MarkdownInline } from "@/lib/policies/markdown";

function Inline({ nodes }: { nodes: MarkdownInline[] }) {
  return nodes.map((node, index) => {
    switch (node.type) {
      case "text":
        return node.value;
      case "strong":
        return (
          <strong key={index} className="font-bold text-ink">
            <Inline nodes={node.children} />
          </strong>
        );
      case "link":
        return (
          <Link key={index} href={node.href}>
            <Inline nodes={node.children} />
          </Link>
        );
    }
  });
}

function Block({ block }: { block: MarkdownBlock }) {
  switch (block.type) {
    case "heading":
      // The article's title is an <h2>, so its sections start at <h3>.
      return block.level === 2 ? (
        <h3 className="text-title-sm leading-tight font-bold text-ink">
          <Inline nodes={block.children} />
        </h3>
      ) : (
        <h4 className="text-lead leading-tight font-bold text-ink">
          <Inline nodes={block.children} />
        </h4>
      );
    case "paragraph":
      return (
        <p className="text-body leading-6.5 text-muted">
          <Inline nodes={block.children} />
        </p>
      );
    case "list": {
      const List = block.ordered ? "ol" : "ul";
      return (
        <List
          className={`flex flex-col gap-1 pl-5 text-body leading-6.5 text-muted ${
            block.ordered ? "list-decimal" : "list-disc"
          }`}
        >
          {block.items.map((item, index) => (
            <li key={index}>
              <Inline nodes={item} />
            </li>
          ))}
        </List>
      );
    }
  }
}

/** Groups the blocks into one <section> per "## " heading, with 10px inside and 20px between. */
function groupSections(blocks: MarkdownBlock[]): MarkdownBlock[][] {
  const groups: MarkdownBlock[][] = [];
  for (const block of blocks) {
    if ((block.type === "heading" && block.level === 2) || groups.length === 0) {
      groups.push([block]);
    } else {
      groups[groups.length - 1]!.push(block);
    }
  }
  return groups;
}

/** The numbered sections of a policy. */
export function PolicyMarkdown({ blocks }: { blocks: MarkdownBlock[] }): ReactNode {
  return groupSections(blocks).map((group, index) => (
    <section key={index} className="flex flex-col gap-2.5 pt-3">
      {group.map((block, blockIndex) => (
        <Block key={blockIndex} block={block} />
      ))}
    </section>
  ));
}
