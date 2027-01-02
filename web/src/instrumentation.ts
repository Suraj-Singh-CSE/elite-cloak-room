/**
 * Runs once when the server starts. A wrong API_UPSTREAM_URL stops the website at once, with the
 * reason in the log, instead of failing every /api request later: the platform then keeps the last
 * good version running (src/lib/api-upstream.ts).
 */
export async function register() {
  if (process.env.NEXT_RUNTIME === "nodejs") {
    const { checkApiUpstream } = await import("./instrumentation-node");
    checkApiUpstream();
  }
}
