import { parseApiUpstream } from "@/lib/api-upstream";

/** Stops the server when API_UPSTREAM_URL is set but not valid. Node.js only. */
export function checkApiUpstream() {
  try {
    parseApiUpstream(process.env.API_UPSTREAM_URL, {
      development: process.env.NODE_ENV === "development",
    });
  } catch (error) {
    console.error(error instanceof Error ? error.message : "API_UPSTREAM_URL is not valid");
    process.exit(1);
  }
}
