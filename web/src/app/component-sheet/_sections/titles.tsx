import { Container } from "@/components/layout/container";
import { PageHero } from "@/components/sections/page-hero";
import { SectionHeading } from "@/components/sections/section-heading";
import { SectionTitle } from "@/components/ui/section-title";
import { Example, GroupTitle } from "./parts";

export function Titles() {
  return (
    <>
      <Container>
        <GroupTitle>{'PageHero: eyebrow, title, lead (default: size="default")'}</GroupTitle>
      </Container>
      <PageHero
        eyebrow="Pricing"
        title={
          <>
            Simple, student-friendly <em>pricing</em>
          </>
        }
        lead="60 days of storage included. Free pick-up and drop-off when you book 2+ days ahead. No hidden charges."
      />
      <Container>
        <GroupTitle>{'PageHero size="compact", for the policy pages'}</GroupTitle>
      </Container>
      <PageHero
        eyebrow="Legal"
        title="Policies"
        lead="Clear rules, written simply."
        size="compact"
      />
      <Container>
        <GroupTitle>SectionTitle</GroupTitle>
        <div className="flex flex-col gap-8">
          <Example caption={'as="h2" (default)'}>
            <SectionTitle>
              <strong>Add</strong>-ons
            </SectionTitle>
          </Example>
          <Example caption={'as="h3" (looks the same)'}>
            <SectionTitle as="h3">
              <strong>Which plan</strong> is right for me?
            </SectionTitle>
          </Example>
        </div>

        <GroupTitle>SectionHeading: SectionTitle with an optional eyebrow and subtitle</GroupTitle>
        <div className="flex flex-col gap-10">
          <Example caption={'subtitle (default: align="left")'}>
            <SectionHeading
              title={
                <>
                  <strong>Add</strong>-ons
                </>
              }
              subtitle="Add what you need on top of any plan."
            />
          </Example>
          <Example caption={'align="center" subtitle, as on the home page'}>
            <SectionHeading
              align="center"
              title={
                <>
                  <strong>Student-friendly</strong> Plans
                </>
              }
              subtitle="60 days of storage included. Free pick-up and drop-off when you book 2+ days ahead."
            />
          </Example>
          <Example caption="eyebrow">
            <SectionHeading
              eyebrow="Why us"
              title={
                <>
                  <strong>How we keep</strong> your things safe
                </>
              }
            />
          </Example>
        </div>
      </Container>
    </>
  );
}
