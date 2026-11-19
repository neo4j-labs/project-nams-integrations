import { afterAll, afterEach, beforeAll, describe, expect, it } from "vitest";
import { delay, http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { MemoryClient } from "../../src/client.js";
import * as nams from "../../src/index.js";
import type { MemoryClientOptions } from "../../src/types.js";
import {
  AuthenticationError,
  BadRequestError,
  ForbiddenError,
  InvalidLimitError,
  TransportError,
  ValidationError,
} from "../../src/index.js";

const ENDPOINT = "https://memory.test/v1";

const server = setupServer();

beforeAll(() => server.listen({ onUnhandledRequest: "error" }));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

const CONVERSATION = "11111111-1111-1111-1111-111111111111";
const MESSAGE = {
  id: "22222222-2222-2222-2222-222222222222",
  conversationId: CONVERSATION,
  role: "user",
  content: "Find hotels in Zermatt",
  createdAt: "2026-11-12T00:00:00Z",
};

/** Answers successive requests with `replies` in order and counts them. */
function sequence(...replies: (() => Response)[]): { handler: () => Response; count: () => number } {
  let sent = 0;
  return {
    handler: () => replies[Math.min(sent++, replies.length - 1)]!(),
    count: () => sent,
  };
}

function refusal(status: number, error: string, retryAfter?: string): () => Response {
  const headers: Record<string, string> = retryAfter === undefined ? {} : { "Retry-After": retryAfter };
  return () => HttpResponse.json({ error, message: `refused: ${error}` }, { status, headers });
}

async function failure(
  call: (client: MemoryClient) => Promise<unknown>,
  options: Partial<MemoryClientOptions> = {},
): Promise<unknown> {
  const client = new MemoryClient({ endpoint: ENDPOINT, apiKey: "nams_test_key", ...options });
  try {
    await call(client);
  } catch (error) {
    return error;
  } finally {
    await client.close();
  }
  throw new Error("expected the call to fail");
}

describe("REST errors", () => {
  it("types a 403 as ForbiddenError, which is still an AuthenticationError", async () => {
    server.use(
      http.get(`${ENDPOINT}/conversations`, () =>
        HttpResponse.json({ error: "not a member of workspace" }, { status: 403 }),
      ),
    );

    const error = await failure((client) => client.shortTerm.listConversations());

    expect(error).toBeInstanceOf(AuthenticationError);
    expect(error).toBeInstanceOf(ForbiddenError);
    expect(error).toMatchObject({
      name: "ForbiddenError",
      statusCode: 403,
      responseBody: { error: "not a member of workspace" },
      message: "list_conversations failed: HTTP 403: not a member of workspace",
    });
  });

  it("names the method, status, code and text of a 401", async () => {
    server.use(
      http.get(`${ENDPOINT}/conversations`, () =>
        HttpResponse.json({ error: "unauthorized", message: "invalid API key" }, { status: 401 }),
      ),
    );

    const error = await failure((client) => client.shortTerm.listConversations());

    expect(error).toMatchObject({
      name: "AuthenticationError",
      message: "list_conversations failed: HTTP 401: unauthorized: invalid API key",
    });
  });

  it("names only the method and status when the body says nothing", async () => {
    server.use(http.get(`${ENDPOINT}/conversations`, () => new HttpResponse("upstream broke", { status: 500 })));

    const error = await failure((client) => client.shortTerm.listConversations());

    expect(error).toMatchObject({ name: "TransportError", message: "list_conversations failed: HTTP 500" });
  });

  it("types a 403 from connect() as ForbiddenError", async () => {
    server.use(
      http.get(`${ENDPOINT}/conversations`, () =>
        HttpResponse.json({ error: "not a member of workspace" }, { status: 403 }),
      ),
    );

    const error = await failure((client) => client.connect());

    expect(error).toBeInstanceOf(ForbiddenError);
    expect(error).toMatchObject({ statusCode: 403 });
  });

  it("types a 400 from connect() as BadRequestError, as NAMS answers an admin key that names no workspace", async () => {
    server.use(
      http.get(`${ENDPOINT}/conversations`, () =>
        HttpResponse.json({ error: "workspace_id required" }, { status: 400 }),
      ),
    );

    const error = await failure((client) => client.connect());

    expect(error).toBeInstanceOf(BadRequestError);
    expect(error).toMatchObject({
      statusCode: 400,
      code: "workspace_id required",
      responseBody: { error: "workspace_id required" },
      message: "connect failed: HTTP 400: workspace_id required",
    });
  });

  it("types a 400 as BadRequestError, a TransportError apart from client-side ValidationError", async () => {
    server.use(
      http.get(`${ENDPOINT}/conversations`, () =>
        HttpResponse.json({ error: "unknown field: threshold" }, { status: 400 }),
      ),
    );

    const error = await failure((client) => client.shortTerm.listConversations());

    expect(error).toMatchObject({ name: "BadRequestError", statusCode: 400 });
    expect(error).toBeInstanceOf(BadRequestError);
    expect(error).toBeInstanceOf(TransportError);
    expect(error).not.toBeInstanceOf(ValidationError);
  });

  it("types a 400 invalid_limit as InvalidLimitError carrying the service's max", async () => {
    server.use(
      http.get(`${ENDPOINT}/conversations`, () =>
        HttpResponse.json(
          { error: "invalid_limit", message: "limit must be between 1 and 200", max: 200 },
          { status: 400 },
        ),
      ),
    );

    const error = await failure((client) => client.shortTerm.listConversations());

    expect(error).toMatchObject({ name: "InvalidLimitError", statusCode: 400, max: 200 });
    expect(error).toBeInstanceOf(InvalidLimitError);
    expect(error).toBeInstanceOf(BadRequestError);
  });
  it.each([
    {
      status: 409,
      type: "ConflictError",
      body: { error: "database_unavailable", message: "workspace database is unavailable", workspaceID: "ws" },
    },
    {
      status: 422,
      type: "UnprocessableEntityError",
      body: { error: "cross_user_merge", message: "entities belong to different users" },
    },
    {
      status: 422,
      type: "UnprocessableEntityError",
      body: {
        error: "schema_violation",
        message: 'Type "Spaceship" is not declared in the active ontology (revision 2)',
        declared_types: ["Person", "Hotel"],
      },
    },
    {
      status: 424,
      type: "ExternalDatabaseError",
      body: { error: "external_database_error", message: "the workspace database refused the query", workspaceID: "ws" },
    },
    {
      status: 429,
      type: "RateLimitError",
      body: { error: "rate_limited", message: "too many requests" },
    },
    {
      status: 503,
      type: "ServiceUnavailableError",
      body: { error: "user_partition_not_ready", message: "the user's memory is being prepared", workspaceId: "ws" },
    },
  ])("types a $status $body.error as $type", async ({ status, type, body }) => {
    server.use(http.get(`${ENDPOINT}/conversations`, () => HttpResponse.json(body, { status })));

    const error = await failure((client) => client.shortTerm.listConversations());

    expect(error).toMatchObject({ name: type, statusCode: status, code: body.error, responseBody: body });
    expect((error as Error).message).toBe(`list_conversations failed: HTTP ${status}: ${body.error}: ${body.message}`);
    expect(error).toBeInstanceOf(nams[type as keyof typeof nams] as new () => unknown);
    expect(error).toBeInstanceOf(TransportError);
  });
  it("reads the code from a {code, error} body, where error is the text", async () => {
    server.use(
      http.get(`${ENDPOINT}/conversations`, () =>
        HttpResponse.json({ code: "database_busy", error: "the workspace database is busy" }, { status: 409 }),
      ),
    );

    const error = await failure((client) => client.shortTerm.listConversations());

    expect(error).toMatchObject({ name: "ConflictError", code: "database_busy" });
    expect((error as Error).message).toBe(
      "list_conversations failed: HTTP 409: database_busy: the workspace database is busy",
    );
  });
  it("reads Retry-After seconds into retryAfter", async () => {
    server.use(
      http.get(`${ENDPOINT}/conversations`, () =>
        HttpResponse.json(
          { error: "rate_limited", message: "too many feedback requests" },
          { status: 429, headers: { "Retry-After": "3600" } },
        ),
      ),
    );

    const error = await failure((client) => client.shortTerm.listConversations());

    expect(error).toMatchObject({ name: "RateLimitError", retryAfter: 3600 });
  });
});

describe("REST retry", () => {
  it("sends a POST again after a refusal that NAMS made before acting", async () => {
    const replies = sequence(refusal(503, "writes_paused", "0"), () => HttpResponse.json(MESSAGE, { status: 201 }));
    server.use(http.post(`${ENDPOINT}/conversations/${CONVERSATION}/messages`, replies.handler));
    const client = new MemoryClient({ endpoint: ENDPOINT, apiKey: "nams_test_key" });

    const message = await client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt");
    await client.close();

    expect(message.id).toBe(MESSAGE.id);
    expect(replies.count()).toBe(2);
  });
  it("sends a POST again after a 429 rate_limited with Retry-After", async () => {
    const replies = sequence(refusal(429, "rate_limited", "0"), () => HttpResponse.json(MESSAGE, { status: 201 }));
    server.use(http.post(`${ENDPOINT}/conversations/${CONVERSATION}/messages`, replies.handler));
    const client = new MemoryClient({ endpoint: ENDPOINT, apiKey: "nams_test_key" });

    const message = await client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt");
    await client.close();

    expect(message.id).toBe(MESSAGE.id);
    expect(replies.count()).toBe(2);
  });

  it("gives up after two retries by default", async () => {
    const refused = refusal(409, "database_busy", "0");
    const replies = sequence(refused, refused, refused, () => HttpResponse.json(MESSAGE, { status: 201 }));
    server.use(http.post(`${ENDPOINT}/conversations/${CONVERSATION}/messages`, replies.handler));

    const error = await failure((client) => client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt"));

    expect(error).toMatchObject({ name: "ConflictError", code: "database_busy" });
    expect(replies.count()).toBe(3);
  });
  it("fails at once when Retry-After is longer than 120 seconds", { timeout: 2000 }, async () => {
    const replies = sequence(refusal(503, "writes_paused", "121"), () => HttpResponse.json(MESSAGE, { status: 201 }));
    server.use(http.post(`${ENDPOINT}/conversations/${CONVERSATION}/messages`, replies.handler));

    const error = await failure((client) => client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt"));

    expect(error).toMatchObject({ name: "ServiceUnavailableError", code: "writes_paused", retryAfter: 121 });
    expect(replies.count()).toBe(1);
  });
  it.each([
    { case: "a listed code without Retry-After", status: 409, error: "database_busy", retryAfter: undefined },
    { case: "Retry-After on an unlisted code", status: 503, error: "db_unreachable", retryAfter: "0" },
    { case: "a 429 with another code and Retry-After", status: 429, error: "too_many_attempts", retryAfter: "0" },
    { case: "a 429 without Retry-After", status: 429, error: "too_many_attempts", retryAfter: undefined },
    { case: "Retry-After as an HTTP date", status: 503, error: "writes_paused", retryAfter: "Wed, 21 Oct 2026 07:28:00 GMT" },
  ])("does not send again for $case", async ({ status, error: code, retryAfter }) => {
    const replies = sequence(refusal(status, code, retryAfter), () => HttpResponse.json(MESSAGE, { status: 201 }));
    server.use(http.post(`${ENDPOINT}/conversations/${CONVERSATION}/messages`, replies.handler));

    const error = await failure((client) => client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt"));

    expect(error).toMatchObject({ statusCode: status, code });
    expect(replies.count()).toBe(1);
  });
  it.each([
    {
      case: "a 502 on a GET",
      route: http.get,
      path: "/conversations",
      reply: refusal(502, "bad_gateway"),
      call: (client: MemoryClient) => client.shortTerm.listConversations(),
    },
    {
      case: "a 503 with an unlisted code and Retry-After on a DELETE",
      route: http.delete,
      path: `/conversations/${CONVERSATION}`,
      reply: refusal(503, "db_unreachable", "0"),
      call: (client: MemoryClient) => client.shortTerm.deleteConversation(CONVERSATION),
    },
    {
      case: "a 502 on a POST",
      route: http.post,
      path: `/conversations/${CONVERSATION}/messages`,
      reply: refusal(502, "bad_gateway"),
      call: (client: MemoryClient) => client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt"),
    },
  ])("does not send again after $case", async ({ route, path, reply, call }) => {
    const replies = sequence(reply, () => HttpResponse.json({ conversations: [] }));
    server.use(route(`${ENDPOINT}${path}`, replies.handler));

    const error = await failure(call);

    expect(error).toBeInstanceOf(TransportError);
    expect(replies.count()).toBe(1);
  });

  it("sends a GET again after a dropped connection, after a short wait", async () => {
    const replies = sequence(() => HttpResponse.error(), () => HttpResponse.json({ conversations: [] }));
    server.use(http.get(`${ENDPOINT}/conversations`, replies.handler));
    const client = new MemoryClient({ endpoint: ENDPOINT, apiKey: "nams_test_key" });

    const started = Date.now();
    const { conversations } = await client.shortTerm.listConversations();
    await client.close();

    expect(conversations).toEqual([]);
    expect(Date.now() - started).toBeGreaterThanOrEqual(450);
  });
  const ENTITY = "33333333-3333-3333-3333-333333333333";
  it.each([
    {
      verb: "PUT",
      route: http.put,
      path: `/entities/${ENTITY}`,
      success: () => HttpResponse.json({ status: "updated", entity: { id: ENTITY, name: "Alice Smith", type: "person" } }),
      call: (client: MemoryClient) => client.longTerm.updateEntity(ENTITY, { name: "Alice Smith" }),
    },
    {
      verb: "DELETE",
      route: http.delete,
      path: `/conversations/${CONVERSATION}`,
      success: () => new HttpResponse(null, { status: 204 }),
      call: (client: MemoryClient) => client.shortTerm.deleteConversation(CONVERSATION),
    },
  ])("sends a $verb again after a dropped connection", async ({ route, path, success, call }) => {
    const replies = sequence(() => HttpResponse.error(), success);
    server.use(route(`${ENDPOINT}${path}`, replies.handler));
    const client = new MemoryClient({ endpoint: ENDPOINT, apiKey: "nams_test_key" });

    await call(client);
    await client.close();

    expect(replies.count()).toBeGreaterThanOrEqual(2);
  });

  it("does not send a POST again after a dropped connection, since NAMS may have acted on it", async () => {
    const replies = sequence(() => HttpResponse.error(), () => HttpResponse.json(MESSAGE, { status: 201 }));
    server.use(http.post(`${ENDPOINT}/conversations/${CONVERSATION}/messages`, replies.handler));

    const error = await failure((client) => client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt"));

    expect(error).toBeInstanceOf(nams.ConnectionError);
    expect(replies.count()).toBe(1);
  });
  it("sends a GET again after it times out", async () => {
    let sent = 0;
    server.use(
      http.get(`${ENDPOINT}/conversations`, async () => {
        if (sent++ === 0) await delay(1000);
        return HttpResponse.json({ conversations: [] });
      }),
    );
    const client = new MemoryClient({ endpoint: ENDPOINT, apiKey: "nams_test_key", timeout: 100 });

    const { conversations } = await client.shortTerm.listConversations();
    await client.close();

    expect(conversations).toEqual([]);
  });
  it("waits up to 60 seconds for clearAllData, longer than the client timeout", async () => {
    const replies = sequence(() => HttpResponse.json({ status: "deleted", deleted: {} }));
    server.use(
      http.delete(`${ENDPOINT}/memory/all`, async () => {
        await delay(300);
        return replies.handler();
      }),
    );
    const client = new MemoryClient({ endpoint: ENDPOINT, apiKey: "nams_test_key", timeout: 100, maxRetries: 0 });

    await client.clearAllData();
    await client.close();

    expect(replies.count()).toBe(1);
  });
  it("sends once when maxRetries is 0", async () => {
    const replies = sequence(refusal(503, "writes_paused", "0"), () => HttpResponse.json(MESSAGE, { status: 201 }));
    server.use(http.post(`${ENDPOINT}/conversations/${CONVERSATION}/messages`, replies.handler));

    const error = await failure(
      (client) => client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt"),
      { maxRetries: 0 },
    );

    expect(error).toMatchObject({ name: "ServiceUnavailableError", code: "writes_paused" });
    expect(replies.count()).toBe(1);
  });
  it("fails at once when Retry-After is longer than maxRetryWait", { timeout: 2000 }, async () => {
    const replies = sequence(refusal(409, "database_busy", "6"), () => HttpResponse.json(MESSAGE, { status: 201 }));
    server.use(http.post(`${ENDPOINT}/conversations/${CONVERSATION}/messages`, replies.handler));

    const error = await failure(
      (client) => client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt"),
      { maxRetryWait: 5 },
    );

    expect(error).toMatchObject({ name: "ConflictError", code: "database_busy", retryAfter: 6 });
    expect(replies.count()).toBe(1);
  });
  it("stops waiting to retry when the client's signal aborts", { timeout: 2000 }, async () => {
    const controller = new AbortController();
    const replies = sequence(refusal(503, "writes_paused", "60"), () => HttpResponse.json(MESSAGE, { status: 201 }));
    server.use(
      http.post(`${ENDPOINT}/conversations/${CONVERSATION}/messages`, () => {
        setTimeout(() => controller.abort(), 50);
        return replies.handler();
      }),
    );

    const error = await failure(
      (client) => client.shortTerm.addMessage(CONVERSATION, "user", "Find hotels in Zermatt"),
      { signal: controller.signal },
    );

    expect(error).toMatchObject({ name: "AbortError" });
    expect(replies.count()).toBe(1);
  });
  it("aborts a request in flight when the client's signal aborts, without sending it again", async () => {
    const controller = new AbortController();
    let sent = 0;
    server.use(
      http.get(`${ENDPOINT}/conversations`, async () => {
        sent++;
        setTimeout(() => controller.abort(), 50);
        await delay(1000);
        return HttpResponse.json({ conversations: [] });
      }),
    );

    const error = await failure((client) => client.shortTerm.listConversations(), { signal: controller.signal });

    expect(error).toMatchObject({ name: "AbortError" });
    expect(sent).toBe(1);
  });
});
