import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { MemoryClient } from "../../src/client.js";
import type { MemoryClientOptions } from "../../src/types.js";

const ENDPOINT = "https://memory.test/v1";
const WORKSPACE = "6f1c2a7e-0d4b-4c8e-9a51-3b7d2e8f4c10";

const server = setupServer();

beforeAll(() => server.listen({ onUnhandledRequest: "error" }));
afterEach(() => {
  server.resetHandlers();
  vi.unstubAllEnvs();
});
afterAll(() => server.close());

/** Answers every request under `base` and records the X-Workspace-Id each one carried. */
function recordWorkspaceHeaders(base: string, reply: () => Response): (string | null)[] {
  const seen: (string | null)[] = [];
  server.use(
    http.all(`${base}/*`, ({ request }) => {
      seen.push(request.headers.get("x-workspace-id"));
      return reply();
    }),
  );
  return seen;
}

async function run(options: MemoryClientOptions, call: (client: MemoryClient) => Promise<unknown>): Promise<void> {
  const client = new MemoryClient({ apiKey: "nams_test_key", ...options });
  try {
    await call(client);
  } finally {
    await client.close();
  }
}

describe("workspace selection", () => {
  it.each([
    ["connect", (c: MemoryClient) => c.connect()],
    ["listConversations", (c: MemoryClient) => c.shortTerm.listConversations()],
  ])("sends workspaceId as X-Workspace-Id on %s", async (_name, call) => {
    const seen = recordWorkspaceHeaders(ENDPOINT, () => HttpResponse.json({ conversations: [] }));

    await run({ endpoint: ENDPOINT, workspaceId: WORKSPACE }, call);

    expect(seen).toEqual([WORKSPACE]);
  });

  it("reads the workspace from MEMORY_WORKSPACE_ID when the option is absent", async () => {
    vi.stubEnv("MEMORY_WORKSPACE_ID", WORKSPACE);
    const seen = recordWorkspaceHeaders(ENDPOINT, () => HttpResponse.json({ conversations: [] }));

    await run({ endpoint: ENDPOINT }, (c) => c.shortTerm.listConversations());

    expect(seen).toEqual([WORKSPACE]);
  });

  it("sends no X-Workspace-Id without a workspace", async () => {
    vi.stubEnv("MEMORY_WORKSPACE_ID", undefined);
    const seen = recordWorkspaceHeaders(ENDPOINT, () => HttpResponse.json({ conversations: [] }));

    await run({ endpoint: ENDPOINT }, (c) => c.shortTerm.listConversations());

    expect(seen).toEqual([null]);
  });

  it("keeps an X-Workspace-Id entry of headers over workspaceId", async () => {
    const seen = recordWorkspaceHeaders(ENDPOINT, () => HttpResponse.json({ conversations: [] }));

    await run(
      { endpoint: ENDPOINT, workspaceId: WORKSPACE, headers: { "x-workspace-id": "explicit" } },
      (c) => c.shortTerm.listConversations(),
    );

    expect(seen).toEqual(["explicit"]);
  });

  it.each([
    ["listApiKeys", (c: MemoryClient) => c.auth.listApiKeys()],
    ["createApiKey", (c: MemoryClient) => c.auth.createApiKey({ label: "ci", category: "admin" })],
    ["revokeApiKey", (c: MemoryClient) => c.auth.revokeApiKey("k1")],
    ["revealApiKey", (c: MemoryClient) => c.auth.revealApiKey("k1")],
    ["rotateApiKey", (c: MemoryClient) => c.auth.rotateApiKey("k1")],
    ["refreshAccessToken", (c: MemoryClient) => c.auth.refreshAccessToken("r1")],
  ])("sends no X-Workspace-Id on the account-level route of %s", async (_name, call) => {
    const seen = recordWorkspaceHeaders(`${ENDPOINT}/auth`, () =>
      HttpResponse.json({ id: "k1", label: "ci", keys: [], token: "t", refresh_token: "r" }),
    );

    await run({ endpoint: ENDPOINT, workspaceId: WORKSPACE }, call);

    expect(seen).toEqual([null]);
  });

  it.each([
    ["workspace.create", (c: MemoryClient) => c.workspace.create("travel")],
    ["workspace.list", (c: MemoryClient) => c.workspace.list()],
    ["workspace.listMyInvitations", (c: MemoryClient) => c.workspace.listMyInvitations()],
    ["workspace.acceptInvitation", (c: MemoryClient) => c.workspace.acceptInvitation("i1")],
    ["workspace.declineInvitation", (c: MemoryClient) => c.workspace.declineInvitation("i1")],
    ["workspace.leave", (c: MemoryClient) => c.workspace.leave("w2")],
  ])("sends no X-Workspace-Id on the account-level route of %s", async (_name, call) => {
    const seen = recordWorkspaceHeaders(ENDPOINT, () =>
      HttpResponse.json({ id: "w2", name: "travel", workspaces: [], invitations: [], invitation: { id: "i1" } }),
    );

    await run({ endpoint: ENDPOINT, workspaceId: WORKSPACE }, call);

    expect(seen).toEqual([null]);
  });

  it.each([
    ["workspace.get", (c: MemoryClient) => c.workspace.get()],
    ["workspace.provision", (c: MemoryClient) => c.workspace.provision()],
    ["workspace.getResolutionConfig", (c: MemoryClient) => c.workspace.getResolutionConfig()],
  ])("sends workspaceId as X-Workspace-Id on %s, which acts on the workspace", async (_name, call) => {
    const seen = recordWorkspaceHeaders(ENDPOINT, () => HttpResponse.json({ id: WORKSPACE, name: "default", status: "active" }));

    await run({ endpoint: ENDPOINT, workspaceId: WORKSPACE }, call);

    expect(seen).toEqual([WORKSPACE]);
  });

  it("sends no X-Workspace-Id on the bridge transport, which has no workspaces", async () => {
    const seen = recordWorkspaceHeaders("http://bridge.test", () => HttpResponse.json([]));

    await run({ endpoint: "http://bridge.test", workspaceId: WORKSPACE }, (c) => c.shortTerm.listSessions());

    expect(seen).toEqual([null]);
  });
});
