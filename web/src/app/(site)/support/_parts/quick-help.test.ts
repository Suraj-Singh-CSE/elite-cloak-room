import { expect, test } from "vitest";
import { supportInfo } from "@/content/support";
import { routes } from "@/lib/routes";

test("Quick help links go to existing pages", () => {
  expect(supportInfo.quickHelp.links.map((link) => link.href)).toEqual([
    `${routes.pricing}#faq`,
    routes.howItWorks,
    routes.refundPolicy,
    routes.itemsWeCantStore,
  ]);
});
