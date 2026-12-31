import { Container } from "@/components/layout/container";
import { PageHeader } from "@/components/ui/page-header";
import { SectionTitle } from "@/components/ui/section-title";
import { Example, GroupTitle } from "./parts";

export function Titles() {
  return (
    <>
      <Container>
        <GroupTitle>PageHeader: eyebrow, title, lead</GroupTitle>
      </Container>
      <PageHeader
        eyebrow="Pricing"
        title={
          <>
            Simple, student-friendly <em>pricing</em>
          </>
        }
        lead="60 days of storage included. Free pick-up and drop-off when you book 2+ days ahead. No hidden charges."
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
      </Container>
    </>
  );
}
