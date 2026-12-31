import { Container } from "@/components/layout/container";
import { PageHero } from "@/components/sections/page-hero";
import { loadPolicy } from "@/lib/policies/load-policy";
import { policies, type PolicySlug } from "@/lib/policies/policy-list";
import { pageMetadata } from "@/lib/page-metadata";
import { PolicyMarkdown } from "./policy-markdown";
import { PolicyMenu } from "./policy-menu";

/** Title, description and address of a policy page, from its Markdown file. */
export function policyMetadata(slug: PolicySlug) {
  const { title, summary } = loadPolicy(slug);
  const { href } = policies.find((policy) => policy.slug === slug)!;
  return pageMetadata({ title, description: summary, path: href });
}

/** A policy page: the "Policies" band, the policy menu and the policy itself. */
export function PolicyPage({ slug }: { slug: PolicySlug }) {
  const policy = loadPolicy(slug);
  const titleId = "policy-title";

  return (
    <>
      <PageHero
        eyebrow="Legal"
        title="Policies"
        lead="Clear rules, written simply."
        size="compact"
      />
      <Container className="flex flex-col gap-8 pt-10 pb-16 md:pt-16 md:pb-24 lg:flex-row lg:items-start lg:gap-14">
        <PolicyMenu current={slug} />

        <article aria-labelledby={titleId} className="flex min-w-0 flex-1 flex-col gap-5">
          <h2 id={titleId} className="text-heading leading-tight font-bold text-ink md:text-heading-lg">
            {policy.title}
          </h2>
          <p className="text-body-sm leading-tight font-medium text-muted">
            Last updated: {policy.lastUpdated}
          </p>

          <div className="flex flex-col gap-2 rounded-xl bg-lavender-soft px-6 py-5 text-body-md text-navy">
            <p className="leading-tight font-bold">In short</p>
            <p className="leading-5.75">{policy.summary}</p>
          </div>

          {policy.draftNote && (
            <p className="self-start rounded-sm bg-coral-soft px-3.5 py-2.5 text-label leading-tight font-medium text-coral">
              {policy.draftNote}
            </p>
          )}

          <PolicyMarkdown blocks={policy.blocks} />
        </article>
      </Container>
    </>
  );
}
