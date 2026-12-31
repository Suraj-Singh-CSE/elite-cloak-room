import type { TeamMember } from "@/content/about";

/**
 * A member of the team. The photo is not in the repository yet, so a dashed circle shows where it
 * goes, as in the design.
 */
export function TeamCard({ member }: { member: TeamMember }) {
  return (
    <li className="flex flex-col items-center gap-3 rounded-2xl bg-page px-6 py-7 text-center">
      <span
        aria-hidden="true"
        className="size-24 shrink-0 rounded-full border-[1.5px] border-dashed border-lavender bg-lavender-faint"
      />
      <h3 className="text-lead leading-tight font-bold text-navy">{member.name}</h3>
      <p className="text-body-sm leading-tight font-medium text-coral">{member.role}</p>
      <p className="text-label leading-tight text-muted">{member.bio}</p>
    </li>
  );
}
