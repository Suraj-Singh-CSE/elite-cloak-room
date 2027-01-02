// @vitest-environment node
import { afterEach, expect, test, vi } from "vitest";

afterEach(() => {
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
  vi.resetModules();
});

async function route() {
  return import("./route");
}

test("without API_UPSTREAM_URL every address here is a 404, and nothing is sent", async () => {
  vi.stubEnv("API_UPSTREAM_URL", "");
  const fetch = vi.fn();
  vi.stubGlobal("fetch", fetch);
  const { GET, POST } = await route();

  expect((await GET(new Request("http://localhost:3000/api/v1/health"))).status).toBe(404);
  expect((await POST(new Request("http://localhost:3000/api/v1/auth/refresh", { method: "POST" }))).status).toBe(404);
  expect(fetch).not.toHaveBeenCalled();
});

test("with API_UPSTREAM_URL the request goes to the API", async () => {
  vi.stubEnv("API_UPSTREAM_URL", "https://api.example.org");
  const fetch = vi.fn(async () => new Response('{"status":"UP"}', { status: 200 }));
  vi.stubGlobal("fetch", fetch);
  const { GET } = await route();

  const response = await GET(new Request("https://web.example.org/api/v1/health"));

  expect(response.status).toBe(200);
  expect(await response.json()).toEqual({ status: "UP" });
  expect(String((fetch.mock.calls[0] as unknown[])[0])).toBe("https://api.example.org/api/v1/health");
});

test("a wrong API_UPSTREAM_URL gives 500 and is not sent anywhere", async () => {
  vi.stubEnv("API_UPSTREAM_URL", "http://api.example.org");
  const fetch = vi.fn();
  vi.stubGlobal("fetch", fetch);
  const error = vi.spyOn(console, "error").mockImplementation(() => {});
  const { GET } = await route();

  expect((await GET(new Request("https://web.example.org/api/v1/health"))).status).toBe(500);
  expect(fetch).not.toHaveBeenCalled();
  error.mockRestore();
});
