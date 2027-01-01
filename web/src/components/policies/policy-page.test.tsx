import { render, screen, within } from "@testing-library/react";
import { expect, test } from "vitest";
import { routes } from "@/lib/routes";
import { PolicyMarkdown } from "./policy-markdown";
import { PolicyPage, policyMetadata } from "./policy-page";

test("a policy page has one h1, the policy menu and the article", () => {
  render(<PolicyPage slug="terms" />);

  expect(screen.getAllByRole("heading", { level: 1 }).map((h) => h.textContent)).toEqual([
    "Policies",
  ]);

  const menu = screen.getByRole("navigation", { name: "Policies" });
  const links = within(menu).getAllByRole("link");
  expect(links.map((link) => link.getAttribute("href"))).toEqual([
    routes.terms,
    routes.privacy,
    routes.refundPolicy,
    routes.itemsWeCantStore,
  ]);
  const current = links.filter((link) => link.getAttribute("aria-current") === "page");
  expect(current.map((link) => link.textContent)).toEqual(["Terms of Use"]);

  expect(screen.getByRole("link", { name: "Contact support →" })).toHaveAttribute(
    "href",
    routes.support,
  );

  const article = screen.getByRole("article", { name: "Terms of Use" });
  expect(within(article).getByText("Last updated: [date]")).toBeInTheDocument();
  expect(within(article).getByText("In short")).toBeInTheDocument();
  expect(within(article).getByText(/^Draft text for design only/)).toBeInTheDocument();
  expect(within(article).getAllByRole("heading", { level: 3 })).toHaveLength(9);
});

test("HTML in a policy is shown as text", () => {
  const { container } = render(
    <PolicyMarkdown
      blocks={[
        {
          type: "paragraph",
          children: [{ type: "text", value: '<img src=x onerror="alert(1)"><b>bold</b>' }],
        },
      ]}
    />,
  );
  expect(container.querySelector("img, b")).toBeNull();
  expect(container).toHaveTextContent('<img src=x onerror="alert(1)"><b>bold</b>');
});

test("each policy gets its own title, description and address", () => {
  const metadata = policyMetadata("items-we-cant-store");
  expect(metadata.title).toBe("Items we can't store");
  expect(metadata.description).toMatch(/^For everyone's safety/);
  expect(metadata.alternates?.canonical).toMatch(/\/items-we-cant-store$/);
});
