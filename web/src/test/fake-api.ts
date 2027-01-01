import { vi } from "vitest";

/*
 * A fake `fetch` for the API client tests. Each handler answers one path; unknown paths fail the
 * test. Calls are recorded with their method, headers and credentials.
 */

export type RecordedCall = {
  path: string;
  /** The query, such as `kind=PICKUP&from=…` (handlers are still chosen by method and path). */
  query: URLSearchParams;
  method: string;
  authorization: string | null;
  credentials: RequestCredentials | undefined;
  body: unknown;
};

export type Handler = (call: RecordedCall) => Response | Promise<Response>;

export const apiBase = "http://localhost:8080";

export function json(
  status: number,
  body: unknown,
  headers: Record<string, string> = {},
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", ...headers },
  });
}

export function problem(
  status: number,
  extra: Record<string, unknown> = {},
  headers: Record<string, string> = {},
): Response {
  return new Response(
    JSON.stringify({ status, title: "Error", detail: "Fixed text.", requestId: "req-1", ...extra }),
    { status, headers: { "Content-Type": "application/problem+json", ...headers } },
  );
}

export const noContent = () => new Response(null, { status: 204 });

export const tokens = (accessToken: string, expiresIn = 900) =>
  json(200, { accessToken, expiresIn });

export const me = {
  id: "7d6c1c52-0000-4000-8000-000000000001",
  fullName: "Rahul Sharma",
  phoneMasked: "+91********10",
  email: null,
  role: "STUDENT",
  hasPassword: true,
  createdAt: "2027-01-01T10:00:00Z",
};

export function fakeApi(handlers: Record<string, Handler>) {
  const calls: RecordedCall[] = [];
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = new URL(String(input));
    if (url.origin !== apiBase) throw new Error(`Unexpected origin ${url.origin}`);
    const headers = new Headers(init.headers);
    const call: RecordedCall = {
      path: url.pathname,
      query: url.searchParams,
      method: init.method ?? "GET",
      authorization: headers.get("Authorization"),
      credentials: init.credentials,
      body: typeof init.body === "string" ? JSON.parse(init.body) : undefined,
    };
    calls.push(call);
    const key = `${call.method} ${call.path}`;
    const handler = handlers[key];
    if (!handler) throw new Error(`No fake answer for ${key}`);
    return handler(call);
  });
  vi.stubGlobal("fetch", fetchMock);
  return {
    calls,
    fetchMock,
    callsTo: (key: string) => calls.filter((call) => `${call.method} ${call.path}` === key),
  };
}

/** A promise with its resolve function, to hold an answer until the test releases it. */
export function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((r) => {
    resolve = r;
  });
  return { promise, resolve };
}
