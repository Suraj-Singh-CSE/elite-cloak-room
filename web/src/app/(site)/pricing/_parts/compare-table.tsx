import { Icon } from "@/components/ui/icon";
import { cn } from "@/lib/cn";
import type { CompareCell, CompareColumn } from "@/content/pricing";

export type CompareTableProps = {
  caption: string;
  columns: readonly CompareColumn[];
  rows: readonly { label: string; cells: readonly CompareCell[] }[];
  comingSoonLabel: string;
};

function Cell({ cell }: { cell: CompareCell }) {
  if (typeof cell === "string") return <>{cell}</>;
  if ("none" in cell) {
    return (
      <>
        <span aria-hidden="true" className="text-disabled">
          —
        </span>
        <span className="sr-only">Not included</span>
      </>
    );
  }
  return (
    <span className="inline-flex items-center justify-center gap-2 text-success">
      <span className="flex size-5.5 shrink-0 items-center justify-center rounded-full bg-success-soft">
        <Icon name="check" size={13} label={cell.text ? undefined : "Included"} />
      </span>
      {cell.text && (
        <span>
          <span className="sr-only">Included </span>
          {cell.text}
        </span>
      )}
    </span>
  );
}

/** "Which plan is right for me?": the plans side by side, as a real table. */
export function CompareTable({ caption, columns, rows, comingSoonLabel }: CompareTableProps) {
  return (
    // Scrolls sideways on narrow screens instead of squeezing the columns. It takes focus, so
    // keyboard users can scroll it too.
    <div
      role="region"
      aria-label={caption}
      tabIndex={0}
      className="overflow-x-auto rounded-2xl bg-white shadow-card"
    >
      <table className="w-full min-w-200 table-fixed border-collapse text-body-md leading-5">
        <caption className="sr-only">{caption}</caption>
        <colgroup>
          {/* 360px for the labels, plus the table's 28px inner space. */}
          <col className="w-97" />
          {columns.map((column) => (
            <col key={column.id} />
          ))}
        </colgroup>
        <thead className="bg-navy text-body font-bold text-white">
          <tr>
            <td className="py-5 pl-7" />
            {columns.map((column) => (
              <th key={column.id} scope="col" className="px-2 py-5 text-center last:pr-7">
                {column.name}
                {!column.available && (
                  <span className="block text-caption font-medium text-on-navy">
                    {comingSoonLabel}
                  </span>
                )}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, index) => (
            <tr key={row.label} className={cn(index % 2 === 1 && "bg-page/60")}>
              <th scope="row" className="py-4.5 pr-4 pl-7 text-left font-bold text-ink">
                {row.label}
              </th>
              {row.cells.map((cell, cellIndex) => (
                <td
                  key={columns[cellIndex]?.id ?? cellIndex}
                  className="px-2 py-4.5 text-center font-medium text-navy last:pr-7"
                >
                  <Cell cell={cell} />
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
