// @vitest-environment node
import { describe, expect, test, vi } from "vitest";
import {
  forwardToApi,
  maxRequestBodyBytes,
  parseApiUpstream,
  upstreamTimeoutMs,
} from "./api-upstream";

describe("parseApiUpstream", () => {
  test("is off when empty", () => {
    expect(parseApiUpstream(undefined)).toBeUndefined();
    expect(parseApiUpstream("")).toBeUndefined();
    expect(parseApiUpstream("   ")).toBeUndefined();
  });

  test("takes a bare https origin", () => {
    expect(parseApiUpstream("https://ecr-staging-api.onrender.com")).toBe(
      "https://ecr-staging-api.onrender.com",
    );
    expect(parseApiUpstream(" https://api.example.com:8443/ ")).toBe("https://api.example.com:8443");
  });

  test("takes http only in development or for this computer", () => {
    expect(() => parseApiUpstream("http://api:8080")).toThrow(/must use https/);
    expect(() => parseApiUpstream("http://api.example.com")).toThrow(/must use https/);
    expect(parseApiUpstream("http://api:8080", { development: true })).toBe("http://api:8080");
    expect(parseApiUpstream("http://127.0.0.1:8080")).toBe("http://127.0.0.1:8080");
    expect(parseApiUpstream("http://localhost:8080")).toBe("http://localhost:8080");
    expect(parseApiUpstream("http://[::1]:8080")).toBe("http://[::1]:8080");
  });

  test.each([
    "api.example.com",
    "ftp://api.example.com",
    "https://api.example.com/api",
    "https://api.example.com/?x=1",
    "https://api.example.com/?",
    "https://api.example.com/#x",
  ])("refuses %s", (value) => {
    expect(() => parseApiUpstream(value)).toThrow(/API_UPSTREAM_URL/);
  });

  test("refuses a user name or password without repeating it", () => {
    for (const value of ["https://admin:hunter2@api.example.com", "https://hunter2@api.example.com"]) {
      let message = "";
      try {
        parseApiUpstream(value);
      } catch (error) {
        message = (error as Error).message;
      }
      expect(message).toMatch(/user name or a password/);
      expect(message).not.toContain("hunter2");
    }
  });
});

const upstream = "https://api.example.org";

type Sent = { url: URL; init: RequestInit };

function fakeApi(answer: () => Response | Promise<Response>) {
  const sent: Sent[] = [];
  const fetch = vi.fn(async (url: URL | RequestInfo, init?: RequestInit) => {
    sent.push({ url: new URL(String(url)), init: init ?? {} });
    return answer();
  });
  return { fetch: fetch as unknown as typeof globalThis.fetch, sent };
}

/** The one request that reached the fake API. */
function onlyRequest(sent: Sent[]): Sent {
  expect(sent).toHaveLength(1);
  return sent[0] as Sent;
}

describe("forwardToApi", () => {
  test("sends the same method, path, query and raw body, with Origin, Cookie and the signature", async () => {
    const api = fakeApi(() => new Response("{}", { status: 200 }));
    // Bytes that a JSON parser would change: spaces, key order, a non-ASCII character.
    const raw = new TextEncoder().encode('{"b": 1,  "a":"é"}\n');
    const request = new Request(
      "https://ecr-staging-web.onrender.com/api/v1/payments/razorpay/webhook?x=1&y=%2F",
      {
        method: "POST",
        body: raw,
        headers: {
          origin: "https://ecr-staging-web.onrender.com",
          cookie: "__Secure-ecr_refresh=abc",
          "content-type": "application/json",
          "x-razorpay-signature": "sig",
          "x-razorpay-event-id": "evt",
          authorization: "Bearer t",
          "user-agent": "Razorpay-Webhook/v1",
        },
      },
    );

    await forwardToApi(request, upstream, { fetch: api.fetch });

    const { url, init } = onlyRequest(api.sent);
    expect(url.toString()).toBe("https://api.example.org/api/v1/payments/razorpay/webhook?x=1&y=%2F");
    expect(init.method).toBe("POST");
    expect(new Uint8Array(init.body as ArrayBuffer)).toEqual(raw);
    const headers = new Headers(init.headers);
    expect(headers.get("origin")).toBe("https://ecr-staging-web.onrender.com");
    expect(headers.get("cookie")).toBe("__Secure-ecr_refresh=abc");
    expect(headers.get("x-razorpay-signature")).toBe("sig");
    expect(headers.get("x-razorpay-event-id")).toBe("evt");
    expect(headers.get("authorization")).toBe("Bearer t");
    expect(headers.get("content-type")).toBe("application/json");
    expect(init.cache).toBe("no-store");
    expect(init.redirect).toBe("manual");
  });

  test("does not pass on headers of the platform in front or of Next.js", async () => {
    const api = fakeApi(() => new Response(null, { status: 204 }));
    const request = new Request("https://web.example.org/api/v1/health", {
      headers: {
        "x-forwarded-for": "203.0.113.9",
        "x-forwarded-host": "evil.example",
        forwarded: "for=203.0.113.9",
        "x-real-ip": "203.0.113.9",
        "cf-connecting-ip": "203.0.113.9",
        "true-client-ip": "203.0.113.9",
        "cdn-loop": "cloudflare",
        "x-middleware-subrequest": "proxy",
        host: "web.example.org",
        "accept-encoding": "gzip",
        accept: "application/json",
      },
    });

    await forwardToApi(request, upstream, { fetch: api.fetch });

    const { init } = onlyRequest(api.sent);
    expect([...new Headers(init.headers).keys()]).toEqual(["accept"]);
    expect(init.body).toBeUndefined();
  });

  test("returns the status, every Set-Cookie and the headers of the API, and no caching", async () => {
    const answer = new Headers({
      "content-type": "application/problem+json",
      "content-security-policy": "default-src 'none'",
      "retry-after": "30",
      "content-encoding": "gzip",
      "content-length": "999",
      server: "cloudflare",
      "rndr-id": "x",
    });
    answer.append("set-cookie", "__Secure-ecr_refresh=new; Path=/api/v1/auth; Secure; HttpOnly; SameSite=Strict");
    answer.append("set-cookie", "other=1; Path=/; Secure");
    const api = fakeApi(() => new Response('{"status":429}', { status: 429, headers: answer }));

    const response = await forwardToApi(
      new Request("https://web.example.org/api/v1/auth/refresh", { method: "POST" }),
      upstream,
      { fetch: api.fetch },
    );

    expect(response.status).toBe(429);
    expect(await response.text()).toBe('{"status":429}');
    expect(response.headers.getSetCookie()).toEqual([
      "__Secure-ecr_refresh=new; Path=/api/v1/auth; Secure; HttpOnly; SameSite=Strict",
      "other=1; Path=/; Secure",
    ]);
    expect(response.headers.get("content-type")).toBe("application/problem+json");
    expect(response.headers.get("content-security-policy")).toBe("default-src 'none'");
    expect(response.headers.get("retry-after")).toBe("30");
    expect(response.headers.get("cache-control")).toBe("no-store");
    for (const name of ["content-encoding", "content-length", "server", "rndr-id"]) {
      expect(response.headers.has(name)).toBe(false);
    }
  });

  test("keeps the API's own Cache-Control and passes a redirect back", async () => {
    const api = fakeApi(
      () =>
        new Response(null, {
          status: 302,
          headers: { location: "/api/v1/other", "cache-control": "no-cache, no-store" },
        }),
    );

    const response = await forwardToApi(new Request("https://web.example.org/api/v1/x"), upstream, {
      fetch: api.fetch,
    });

    expect(response.status).toBe(302);
    expect(response.headers.get("location")).toBe("/api/v1/other");
    expect(response.headers.get("cache-control")).toBe("no-cache, no-store");
  });

  test("forwards only /api/ and never to another host", async () => {
    const api = fakeApi(() => new Response("{}"));
    for (const path of ["/", "/apix", "/login", "/api/../login"]) {
      const response = await forwardToApi(new Request(`https://web.example.org${path}`), upstream, {
        fetch: api.fetch,
      });
      expect(response.status).toBe(404);
    }
    expect(api.sent).toHaveLength(0);
  });

  test("a path that looks like another host stays on the API", async () => {
    const api = fakeApi(() => new Response("{}"));
    const request = new Request("https://web.example.org/api/v1/x");
    // What a client could send as the raw path: new Request() would already normalise it.
    Object.defineProperty(request, "url", { value: "https://web.example.org//evil.example/api/v1/x" });

    const response = await forwardToApi(request, upstream, { fetch: api.fetch });

    expect(response.status).toBe(404);
    expect(api.sent).toHaveLength(0);
  });

  test("refuses a body over 1 MB", async () => {
    const api = fakeApi(() => new Response("{}"));
    const big = new Uint8Array(maxRequestBodyBytes + 1);

    const response = await forwardToApi(
      new Request("https://web.example.org/api/v1/x", { method: "POST", body: big }),
      upstream,
      { fetch: api.fetch },
    );

    expect(response.status).toBe(413);
    expect(api.sent).toHaveLength(0);
  });

  test("answers 502 when the API cannot be reached, 504 when it is too slow", async () => {
    const error = vi.spyOn(console, "error").mockImplementation(() => {});
    const down = fakeApi(() => Promise.reject(new TypeError("fetch failed")));
    const slow = fakeApi(() => Promise.reject(new DOMException("slow", "TimeoutError")));

    const unreachable = await forwardToApi(new Request("https://web.example.org/api/v1/x"), upstream, {
      fetch: down.fetch,
    });
    const timedOut = await forwardToApi(new Request("https://web.example.org/api/v1/x"), upstream, {
      fetch: slow.fetch,
    });

    expect(unreachable.status).toBe(502);
    expect(timedOut.status).toBe(504);
    expect(unreachable.headers.get("content-type")).toBe("application/problem+json");
    expect(timedOut.headers.get("cache-control")).toBe("no-store");
    expect(error).toHaveBeenCalledTimes(2);
    expect(String(error.mock.calls)).not.toContain("api.example.org");
    expect(upstreamTimeoutMs).toBeGreaterThanOrEqual(30_000);
    error.mockRestore();
  });

  test("sends no body for HEAD and passes no body back", async () => {
    const api = fakeApi(() => new Response("ignored", { status: 200 }));

    const response = await forwardToApi(
      new Request("https://web.example.org/api/v1/health", { method: "HEAD" }),
      upstream,
      { fetch: api.fetch },
    );

    expect(onlyRequest(api.sent).init.body).toBeUndefined();
    expect(await response.text()).toBe("");
  });
});
