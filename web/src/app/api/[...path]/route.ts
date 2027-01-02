import { forwardToApi, parseApiUpstream } from "@/lib/api-upstream";

/*
 * /api/* on the website's own origin, forwarded to the API when API_UPSTREAM_URL is set (Render and
 * other platforms where the website and the API have separate addresses). Without it, as on the
 * Oracle VM (Caddy sends /api/* to the API before the website sees it) and on your own computer,
 * every request here is a 404. See src/lib/api-upstream.ts and docs/deployment-contract.md.
 */

// Read at run time on the server, never written into the build: the same image works everywhere.
export const dynamic = "force-dynamic";
export const runtime = "nodejs";

let upstream: { value?: string; error?: string } | undefined;

function apiUpstream(): { value?: string; error?: string } {
  if (!upstream) {
    try {
      upstream = {
        value: parseApiUpstream(process.env.API_UPSTREAM_URL, {
          development: process.env.NODE_ENV === "development",
        }),
      };
    } catch (error) {
      upstream = { error: error instanceof Error ? error.message : "API_UPSTREAM_URL is not valid" };
    }
  }
  return upstream;
}

async function handle(request: Request): Promise<Response> {
  const { value, error } = apiUpstream();
  if (error) {
    console.error(error);
    return Response.json(
      { type: "about:blank", title: "Internal Server Error", status: 500 },
      { status: 500, headers: { "cache-control": "no-store" } },
    );
  }
  if (!value) {
    return Response.json(
      { type: "about:blank", title: "Not Found", status: 404 },
      { status: 404, headers: { "cache-control": "no-store" } },
    );
  }
  return forwardToApi(request, value);
}

export {
  handle as DELETE,
  handle as GET,
  handle as HEAD,
  handle as OPTIONS,
  handle as PATCH,
  handle as POST,
  handle as PUT,
};
