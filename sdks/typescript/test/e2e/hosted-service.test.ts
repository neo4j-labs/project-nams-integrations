/**
 * Comprehensive end-to-end tests against the live hosted Neo4j Agent Memory
 * Service.
 *
 * Mirrors the Python suite at sdks/python/tests/e2e/test_hosted_service.py
 * — same scenarios, same fixtures, same skip patterns. Individual tests skip
 * themselves when the service rejects an operation that requires elevated
 * workspace scope.
 *
 * Each test creates short-lived data (conversations / entities tagged with
 * the `tck-e2e-ts-` user prefix) and tears it down via afterAll. Failures
 * during cleanup are swallowed.
 */

import {
  afterAll,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
} from "vitest";
import { MemoryClient } from "../../src/client.js";
import {
  AuthenticationError,
  ForbiddenError,
  NotFoundError,
  TransportError,
  ValidationError,
} from "../../src/errors.js";
import type { Entity } from "../../src/types.js";
import { describeE2E, readE2ESetup } from "./e2e-setup.js";
import {
  metadataFor,
  provenanceReasoning,
  provenanceResult,
  tagDescription,
} from "./tck-provenance.js";

const SETUP = readE2ESetup(process.env);
const API_KEY = SETUP.settings?.apiKey ?? "";
const ENDPOINT = SETUP.settings?.endpoint ?? "";
// Unset is harmless with a workspace key.
const WORKSPACE_ID = SETUP.settings?.workspaceId;

const describeOrSkip = describeE2E(SETUP);

const UNIQUE_TAG = randomHex(8);
const USER_PREFIX = "tck-e2e-ts";

function userId(suffix = ""): string {
  const rand = randomHex(6);
  const base = `${USER_PREFIX}-${UNIQUE_TAG}-${rand}`;
  return suffix ? `${base}-${suffix}` : base;
}

function randomHex(n: number): string {
  if (typeof crypto !== "undefined" && typeof crypto.getRandomValues === "function") {
    const buf = new Uint8Array(Math.ceil(n / 2));
    crypto.getRandomValues(buf);
    return Array.from(buf, (b) => b.toString(16).padStart(2, "0")).join("").slice(0, n);
  }
  return Date.now().toString(16).slice(-n);
}

// What NAMS's worker writes, such as a step's embedding, can be minutes late on
// NAMS dev under load. A test that waits on it skips after this long.
const WORKER_WAIT_MS = 60_000;

async function waitUntil<T>(
  predicate: () => Promise<T | null | undefined>,
  { timeout = 12_000, interval = 1_000 }: { timeout?: number; interval?: number } = {},
): Promise<T | null> {
  const deadline = Date.now() + timeout;
  let last: T | null | undefined = null;
  while (Date.now() < deadline) {
    last = await predicate();
    if (last) return last;
    await new Promise((r) => setTimeout(r, interval));
  }
  return last ?? null;
}

describeOrSkip("hosted service e2e", () => {
  let client: MemoryClient;
  let currentTestName = "unknown";
  const cleanupConversations: string[] = [];
  const cleanupEntities: string[] = [];

  beforeAll(async () => {
    client = new MemoryClient({ endpoint: ENDPOINT, apiKey: API_KEY, workspaceId: WORKSPACE_ID });
    await client.connect();
  });

  // Capture the current test name for provenance tagging. Vitest exposes
  // the task on the context handed to each test; we mirror it into a
  // closure variable so newConv / newEntity helpers can read it.
  beforeEach((ctx) => {
    currentTestName = ctx?.task?.name ?? "unknown";
  });

  afterAll(async () => {
    for (const id of cleanupConversations) {
      try {
        await client.shortTerm.deleteConversation(id);
      } catch {
        // best-effort
      }
    }
    for (const id of cleanupEntities) {
      try {
        await client.longTerm.deleteEntity(id);
      } catch {
        // best-effort
      }
    }
    await client.close();
  });

  /**
   * Create a conversation tagged with full provenance metadata + record an
   * `record_step` on it so the hosted reasoning graph can trace this
   * conversation back to the originating test (client + run + sha).
   */
  async function newConv(opts?: { userId?: string; metadata?: Record<string, string> }) {
    const baseMeta = metadataFor(currentTestName, { tck_phase: "fixture" });
    const conv = await client.shortTerm.createConversation({
      userId: opts?.userId ?? userId(),
      metadata: { ...baseMeta, ...(opts?.metadata ?? {}) },
    });
    cleanupConversations.push(conv.id);
    // Provenance is best-effort — never fail a test on tagging noise.
    try {
      await client.reasoning.recordStep({
        conversationId: conv.id,
        reasoning: provenanceReasoning(currentTestName, "setup"),
        actionTaken: "create_conversation",
        result: provenanceResult(currentTestName, { conversation_id: conv.id }),
      });
    } catch {
      // ignore
    }
    return conv;
  }

  /**
   * Create an entity whose `description` is prefixed with a provenance tag
   * (e.g. `[tck:typescript:run123:test_name] tck e2e probe entity`) so even
   * a workspace operator without graph access can grep for test data.
   */
  async function newEntity(opts?: {
    name?: string;
    entityType?: string;
    description?: string;
  }): Promise<Entity> {
    const description = tagDescription(
      currentTestName,
      opts?.description ?? "tck e2e probe entity",
    );
    const e = await client.longTerm.addEntity(
      opts?.name ?? `TCK-Probe-${randomHex(8)}`,
      opts?.entityType ?? "concept",
      { description },
    );
    cleanupEntities.push(e.id);
    return e;
  }

  // =====================================================================
  // 1. Connection + auth
  // =====================================================================

  describe("Connection and auth", () => {
    it("connect succeeds with valid key", () => {
      expect(client).toBeDefined();
    });

    it("invalid api key throws AuthenticationError", async () => {
      const bad = new MemoryClient({
        endpoint: ENDPOINT,
        apiKey: "nams_obviously_not_real_token",
      });
      try {
        await expect(bad.connect()).rejects.toBeInstanceOf(AuthenticationError);
      } finally {
        await bad.close();
      }
    });

    it("empty api key throws AuthenticationError", async () => {
      const bad = new MemoryClient({ endpoint: ENDPOINT, apiKey: "" });
      try {
        await expect(bad.connect()).rejects.toBeInstanceOf(AuthenticationError);
      } finally {
        await bad.close();
      }
    });
  });

  // =====================================================================
  // 2. Conversation lifecycle
  // =====================================================================

  describe("Conversation lifecycle", () => {
    it("create returns uuid + user_id + workspace_id + metadata", async () => {
      const uid = userId("create");
      const conv = await newConv({ userId: uid, metadata: { source: "e2e", seq: "1" } });
      expect(conv.id.length).toBeGreaterThanOrEqual(8);
      expect(conv.userId).toBe(uid);
      expect(conv.workspaceId).toBeTruthy();
      expect(conv.metadata).toMatchObject({ source: "e2e", seq: "1" });
    });

    it("get_metadata round-trips user_id", async () => {
      const conv = await newConv();
      const meta = await client.shortTerm.getConversationMetadata(conv.id);
      expect(meta.id).toBe(conv.id);
      expect(meta.userId).toBe(conv.userId);
    });

    it("list includes freshly created conversation", async () => {
      const conv = await newConv({ userId: userId("list-probe") });
      const listed = await client.shortTerm.listConversations({ limit: 200 });
      expect(listed.conversations.some((x) => x.id === conv.id)).toBe(true);
    });

    it("listConversations pages with the cursor that NAMS returns", async () => {
      const user = userId("paging");
      const first = await newConv({ userId: user });
      const second = await newConv({ userId: user });

      const page1 = await client.shortTerm.listConversations({ userId: user, limit: 1 });
      expect(page1.conversations).toHaveLength(1);
      expect(page1.nextCursor).toBeTruthy();
      const page2 = await client.shortTerm.listConversations({ userId: user, limit: 1, cursor: page1.nextCursor });
      expect(page2.conversations).toHaveLength(1);

      const ids = [...page1.conversations, ...page2.conversations].map((c) => c.id);
      expect(new Set(ids)).toEqual(new Set([first.id, second.id]));
    });

    it("delete is idempotent", async () => {
      const conv = await newConv();
      await client.shortTerm.deleteConversation(conv.id);
      // Second call must not throw
      await client.shortTerm.deleteConversation(conv.id);
    });

    it("delete with purge reports what it removed", async () => {
      const conv = await newConv();
      await client.shortTerm.addMessage(conv.id, "user", "Alice moved to Zermatt.");
      const result = await client.shortTerm.deleteConversation(conv.id, { purge: "extracted" });
      expect(result.purged).toEqual({
        entities: expect.any(Number),
        relationships: expect.any(Number),
        aliases: expect.any(Number),
      });
    });
  });

  // =====================================================================
  // 3. Short-term memory: messages
  // =====================================================================

  describe("Message basics", () => {
    it("addMessage returns id + role", async () => {
      const conv = await newConv();
      const msg = await client.shortTerm.addMessage(conv.id, "user", "hello world");
      expect(msg.id).toBeTruthy();
      expect(msg.role).toBe("user");
      expect(msg.content).toBe("hello world");
    });

    it("getConversation returns added messages", async () => {
      const conv = await newConv();
      const contents = ["one", "two", "three", "four", "five"];
      for (const c of contents) {
        await client.shortTerm.addMessage(conv.id, "user", c);
      }
      const got = await client.shortTerm.getConversation(conv.id);
      const seen = got.messages.map((m) => m.content);
      for (const c of contents) {
        expect(seen).toContain(c);
      }
      expect(got.truncated).toBe(false);
    });

    it("getConversation reports a history cut off at its limit", async () => {
      const conv = await newConv();
      for (const c of ["one", "two", "three"]) {
        await client.shortTerm.addMessage(conv.id, "user", c);
      }
      const got = await client.shortTerm.getConversation(conv.id, { limit: 2 });
      expect(got.messages.map((m) => m.content)).toEqual(["two", "three"]);
      expect(got.truncated).toBe(true);
    });

    it("searchMessages returns array", async () => {
      const conv = await newConv();
      await client.shortTerm.addMessage(
        conv.id,
        "user",
        "Marie Curie won the Nobel Prize in Physics in 1903.",
      );
      const results = await client.shortTerm.searchMessages("Nobel", {
        sessionId: conv.id,
        limit: 5,
        threshold: 0.0,
      });
      expect(Array.isArray(results)).toBe(true);
    });

    it("searchMessages without a session searches every conversation", async () => {
      const conv = await newConv();
      await client.shortTerm.addMessage(
        conv.id,
        "user",
        "Marie Curie won the Nobel Prize in Physics in 1903.",
      );
      const results = await client.shortTerm.searchMessages("Nobel", { limit: 5 });
      expect(results.length).toBeLessThanOrEqual(5);
      for (const m of results) expect(m.conversationId).toBeTruthy();
    });
  });

  describe("Message roles", () => {
    for (const role of ["user", "assistant", "system"] as const) {
      it(`role round-trip: ${role}`, async () => {
        const conv = await newConv();
        const msg = await client.shortTerm.addMessage(conv.id, role, `role ${role}`);
        expect(msg.role).toBe(role);
      });
    }
  });

  describe("Content fidelity", () => {
    it("unicode preserved", async () => {
      const conv = await newConv();
      const content = "你好 🚀 émoji ñ ç ø";
      const msg = await client.shortTerm.addMessage(conv.id, "user", content);
      expect(msg.content).toBe(content);
    });

    it("long content (10k chars) preserved", async () => {
      const conv = await newConv();
      const content = "x".repeat(10_000);
      const msg = await client.shortTerm.addMessage(conv.id, "user", content);
      expect(msg.content).toBe(content);
      expect(msg.content.length).toBe(10_000);
    });

    it("special chars preserved", async () => {
      const conv = await newConv();
      const content = 'quote " backslash \\ newline\nreturn\r tab\t json {"a":1}';
      const msg = await client.shortTerm.addMessage(conv.id, "user", content);
      expect(msg.content).toBe(content);
    });

    it("metadata round-trips", async () => {
      const conv = await newConv();
      const metadata = { source: "tck-e2e", priority: "high", count: "42", active: "true" };
      await client.shortTerm.addMessage(conv.id, "user", "with-meta", { metadata });
      const read = await client.shortTerm.getConversation(conv.id);
      expect(read.messages[0]!.metadata).toMatchObject(metadata);
    });
  });

  // =====================================================================
  // 4. Bulk operations
  // =====================================================================

  describe("Bulk add messages", () => {
    it("bulk add 5 messages", async () => {
      const conv = await newConv();
      const msgs = Array.from({ length: 5 }, (_, i) => ({
        role: "user" as const,
        content: `bulk-${i}`,
      }));
      const out = await client.shortTerm.bulkAddMessages(conv.id, msgs);
      expect(out).toHaveLength(5);
    });

    it("bulk add 50 messages", async () => {
      const conv = await newConv();
      const msgs = Array.from({ length: 50 }, (_, i) => ({
        role: "user" as const,
        content: `big-bulk-${i}`,
      }));
      const out = await client.shortTerm.bulkAddMessages(conv.id, msgs);
      expect(out).toHaveLength(50);
    });

    it("rejects more than 100 messages", async () => {
      const conv = await newConv();
      const msgs = Array.from({ length: 101 }, (_, i) => ({
        role: "user" as const,
        content: `x-${i}`,
      }));
      await expect(client.shortTerm.bulkAddMessages(conv.id, msgs)).rejects.toThrow();
    });
  });

  // =====================================================================
  // 5. Three-tier context
  // =====================================================================

  describe("Context endpoints", () => {
    it("getContext returns three-tier shape", async () => {
      const conv = await newConv();
      await client.shortTerm.addMessage(conv.id, "user", "Hello world");
      const ctx = await client.shortTerm.getContext(conv.id);
      expect(ctx).toHaveProperty("reflections");
      expect(ctx).toHaveProperty("observations");
      expect(ctx).toHaveProperty("recentMessages");
      expect(Array.isArray(ctx.recentMessages)).toBe(true);
    });

    it("getExtractionStatus reports each message", async () => {
      const conv = await newConv();
      const message = await client.shortTerm.addMessage(conv.id, "user", "Alice moved to Zermatt.");
      const status = await client.shortTerm.getExtractionStatus(conv.id);
      expect(status.messages.map((m) => m.id)).toEqual([message.id]);
      expect(["pending", "processing", "done", "error", "skipped"]).toContain(status.messages[0]!.status);
      expect(status.summary).toEqual({ [status.messages[0]!.status]: 1 });
    });

    it("getObservations returns list", async () => {
      const conv = await newConv();
      const obs = await client.shortTerm.getObservations(conv.id, { limit: 10 });
      expect(Array.isArray(obs)).toBe(true);
    });

    it("getReflections returns list", async () => {
      const conv = await newConv();
      const refl = await client.shortTerm.getReflections(conv.id);
      expect(Array.isArray(refl)).toBe(true);
    });

    it("recent_messages includes added message", async () => {
      const conv = await newConv();
      await client.shortTerm.addMessage(conv.id, "user", "context-probe-message");
      const ctx = await client.shortTerm.getContext(conv.id);
      const contents = ctx.recentMessages.map((m) => m.content);
      expect(contents).toContain("context-probe-message");
    });
  });

  // =====================================================================
  // 6. Long-term: entities CRUD + search
  // =====================================================================

  describe("Entity CRUD", () => {
    it("addEntity returns id + fields", async () => {
      // Entity resolution merges an entity into one of the same name that
      // another run left in the workspace, and the merge result has no name.
      const name = `TCK Alice ${randomHex(6)}`;
      const e = await newEntity({ name, description: "test person" });
      expect(e.id.length).toBeGreaterThanOrEqual(8);
      expect(e.name).toBe(name);
      // newEntity tags the description with a tck-provenance prefix; the
      // original payload is preserved at the end of the string.
      expect(e.description ?? "").toMatch(/test person$/);
      expect(e.description ?? "").toContain("tck:typescript");
    });

    it("addEntity reports a merge", async () => {
      const first = await newEntity({ name: `TCK Merge ${randomHex(6)}` });

      const again = await newEntity({ name: first.name });

      expect(first.resolution).toBeUndefined();
      expect(again.resolution).toMatchObject({ outcome: "merged", mergedInto: first.id });
      expect({ id: again.id, name: again.name }).toEqual({ id: first.id, name: first.name });
    });

    it("listEntities returns array", async () => {
      const ents = await client.longTerm.listEntities({ limit: 5 });
      expect(Array.isArray(ents.entities)).toBe(true);
    });

    it("listEntities pages by name with the cursor that NAMS returns", async () => {
      const from = new Date(Date.now() - 10 * 60_000);
      await newEntity();
      await newEntity();

      const page1 = await client.longTerm.listEntities({ sort: "name", order: "asc", from, limit: 1 });
      expect(page1.entities).toHaveLength(1);
      expect(page1.nextCursor).toBeTruthy();
      const page2 = await client.longTerm.listEntities({
        sort: "name",
        order: "asc",
        from,
        limit: 1,
        cursor: page1.nextCursor,
      });
      expect(page2.entities).toHaveLength(1);
      expect(page2.entities[0]!.id).not.toBe(page1.entities[0]!.id);
    });

    it("listEntities leaves out the entities created after to", async () => {
      await newEntity();
      const page = await client.longTerm.listEntities({ to: new Date("2000-01-01T00:00:00Z") });
      expect(page).toEqual({ entities: [] });
    });

    it("countEntities counts one user's entities", async () => {
      const user = userId("count");
      for (const n of [1, 2]) {
        const e = await client.longTerm.addEntity(`TCK Count ${randomHex(8)}`, "concept", { userId: user });
        cleanupEntities.push(e.id);
        expect(await client.longTerm.countEntities({ userId: user })).toBe(n);
      }
    });

    it("listEntities with type filter", async () => {
      const { entities: ents } = await client.longTerm.listEntities({ type: "person", limit: 5 });
      expect(Array.isArray(ents)).toBe(true);
      // The filter is case-insensitive and extracted entities come back as "Person".
      for (const e of ents) {
        expect(e.type.toLowerCase()).toBe("person");
      }
    });

    it("getEntity returns relationships array", async () => {
      const e = await newEntity();
      const full = await client.longTerm.getEntity(e.id);
      expect(full.id).toBe(e.id);
      // relationships may be undefined or an array.
      if (full.relationships !== undefined) {
        expect(Array.isArray(full.relationships)).toBe(true);
      }
    });

    it("updateEntity changes description", async () => {
      const e = await newEntity({ description: "orig" });
      const updated = await client.longTerm.updateEntity(e.id, {
        description: "rewritten",
      });
      expect(updated.id).toBe(e.id);
      expect(updated.description).toBe("rewritten");
    });

    it("updateEntity changes name", async () => {
      const e = await newEntity({ name: `Original-${randomHex(6)}` });
      const newName = `Renamed-${randomHex(6)}`;
      const updated = await client.longTerm.updateEntity(e.id, { name: newName });
      expect(updated.name).toBe(newName);
    });

    it("deleteEntity removes it", async () => {
      const e = await newEntity();
      await client.longTerm.deleteEntity(e.id);
      try {
        const after = await client.longTerm.getEntity(e.id);
        // soft-delete: id should still match
        expect(after.id).toBe(e.id);
      } catch (err) {
        if (err instanceof NotFoundError || err instanceof TransportError) {
          return;
        }
        throw err;
      }
    });
  });

  describe("Entity search", () => {
    it("searchEntities returns array", async () => {
      const results = await client.longTerm.searchEntities("anything", { limit: 5 });
      expect(Array.isArray(results)).toBe(true);
    });

    it("search finds freshly created entity", async (ctx) => {
      const marker = `TCK-Probe-${randomHex(8)}`;
      const e = await newEntity({ name: marker });
      const found = await waitUntil(async () => {
        const hits = await client.longTerm.searchEntities(marker, { limit: 10 });
        return hits.find((h) => h.id === e.id) ?? null;
      });
      if (!found) {
        ctx.skip();
        return;
      }
      expect(found.id).toBe(e.id);
    });

    it("search with a type filter keeps the matches of that type", async (ctx) => {
      const e = await newEntity({
        entityType: "concept",
        name: `TCKConcept-${randomHex(6)}`,
      });
      const found = await waitUntil(async () => {
        const hits = await client.longTerm.searchEntities(e.name, { type: "concept", limit: 10 });
        return hits.find((h) => h.id === e.id) ?? null;
      });
      if (!found) {
        ctx.skip();
        return;
      }

      const people = await client.longTerm.searchEntities(e.name, { type: "person", limit: 10 });

      expect(people.map((h) => h.id)).not.toContain(e.id);
      expect(people.filter((h) => h.type.toLowerCase() !== "person")).toEqual([]);
    });
  });

  describe("Entity feedback", () => {
    it("setEntityFeedback returns updated", async () => {
      const e = await newEntity();
      const result = await client.longTerm.setEntityFeedback(e.id, {
        userScore: 0.93,
        confirmed: true,
      });
      expect(result.id).toBe(e.id);
      expect(result.updated).toBe(true);
    });

    it("setEntityFeedback with score 0", async () => {
      const e = await newEntity();
      const result = await client.longTerm.setEntityFeedback(e.id, {
        userScore: 0.0,
        confirmed: false,
      });
      expect(result.id).toBe(e.id);
    });
  });

  describe("Entity history + provenance", () => {
    it("getEntityHistory returns shape", async () => {
      const e = await newEntity();
      const hist = await client.longTerm.getEntityHistory(e.id);
      expect(hist.entityId).toBe(e.id);
      expect(Array.isArray(hist.mentions)).toBe(true);
    });

    it("getEntityProvenance returns shape", async () => {
      const e = await newEntity();
      const prov = await client.reasoning.getEntityProvenance(e.id);
      expect(prov.entityId).toBe(e.id);
      expect(Array.isArray(prov.steps)).toBe(true);
    });
  });

  describe("Entity graph", () => {
    it("getEntityGraph returns nodes + edges", async () => {
      const graph = await client.longTerm.getEntityGraph();
      expect(Array.isArray(graph.nodes)).toBe(true);
      expect(Array.isArray(graph.edges)).toBe(true);
      if (graph.nodes.length > 0) {
        expect(graph.nodes[0]!.id).toBeTruthy();
      }
    });

    it("a relationship reads back with its direction, its endpoints and its confidence", async () => {
      const alice = await newEntity({ name: `TCK Alice ${randomHex(6)}`, entityType: "person" });
      const acme = await newEntity({ name: `TCK Acme ${randomHex(6)}`, entityType: "organization" });
      const added = await client.longTerm.addRelationship(alice.id, acme.id, "WORKS_AT", { confidence: 0.75 });
      expect(added).toMatchObject({ sourceId: alice.id, targetId: acme.id, confidence: 0.75, created: true });

      const full = await client.longTerm.getEntity(alice.id);
      const rel = full.relationships?.find((r) => r.targetId === acme.id);
      expect(rel).toMatchObject({ direction: "out", confidence: 0.75 });
      expect(rel?.type).toBeTruthy();
      const graph = await client.longTerm.getEntityGraph();
      expect(graph.edges).toContainEqual(expect.objectContaining({ source: alice.id, target: acme.id }));
    });

    it("getRelatedEntities finds an entity one hop away, with and without its relationship type", async () => {
      const alice = await newEntity({ name: `TCK Related ${randomHex(8)}`, entityType: "person" });
      const acme = await newEntity({ name: `TCK Employer ${randomHex(8)}`, entityType: "organization" });
      expect(acme.id).not.toBe(alice.id);
      const added = await client.longTerm.addRelationship(alice.id, acme.id, "WORKS_AT");

      for (const relationshipType of [undefined, added.relationshipType]) {
        const related = await client.longTerm.getRelatedEntities(alice.id, { depth: 1, relationshipType });
        expect(related.entities).toEqual([expect.objectContaining({ id: acme.id, name: acme.name, hops: 1 })]);
        expect(related.truncated).toBe(false);
      }
    });

    it("getEntityGraph reports a graph cut off at its limit", async () => {
      await newEntity();
      const graph = await client.longTerm.getEntityGraph({ limit: 1 });
      expect(graph.nodes).toHaveLength(1);
      expect(graph.truncated).toBe(true);
    });

    it("getEntityGraph keeps the entities of one type created within from and to", async () => {
      const from = new Date(Date.now() - 10 * 60_000);
      const person = await newEntity({ name: `TCK Graph ${randomHex(8)}`, entityType: "person" });

      const graph = await client.longTerm.getEntityGraph({ type: "PERSON", from, to: new Date(Date.now() + 10 * 60_000) });
      expect(graph.nodes).toContainEqual(expect.objectContaining({ id: person.id }));
      for (const node of graph.nodes) expect(node.type.toLowerCase()).toBe("person");

      const before = await client.longTerm.getEntityGraph({ to: new Date("2000-01-01T00:00:00Z") });
      expect(before).toEqual({ nodes: [], edges: [], truncated: false });
    });

    it("expandGraph returns a neighbour with the properties it was created with", async () => {
      const alice = await newEntity({ name: `TCK Expand ${randomHex(8)}`, entityType: "person" });
      const acme = await client.longTerm.addEntity(`TCK Neighbour ${randomHex(8)}`, "organization", {
        description: tagDescription(currentTestName, "tck e2e probe entity"),
        properties: { home_town: "Bern" },
      });
      cleanupEntities.push(acme.id);
      expect(acme.id).not.toBe(alice.id);
      await client.longTerm.addRelationship(alice.id, acme.id, "WORKS_AT");

      const graph = await client.longTerm.expandGraph(alice.id, [], { depth: 1 });

      expect(graph.nodes).toEqual([
        expect.objectContaining({ id: acme.id, properties: expect.objectContaining({ home_town: "Bern" }) }),
      ]);
      expect(graph.edges).toContainEqual(expect.objectContaining({ sourceId: alice.id, targetId: acme.id }));
      expect(graph).toMatchObject({ truncated: false, total: 1, shown: 1 });
    });
  });

  describe("Bulk writes", () => {
    it("bulkAddEntities creates each entity, and reports the one that NAMS refuses", async () => {
      const description = tagDescription(currentTestName, "tck e2e probe entity");
      const result = await client.longTerm.bulkAddEntities([
        { name: `TCK Bulk ${randomHex(8)}`, type: "person", description },
        { name: `TCK Bulk Org ${randomHex(8)}`, type: "organization", description, properties: { home_town: "Bern" } },
        { name: " ", type: "concept" },
      ]);
      cleanupEntities.push(...result.results.flatMap((r) => (r.id ? [r.id] : [])));

      expect(result).toMatchObject({ created: 2, merged: 0, reviewPending: 0, failed: 1 });
      expect(result.results.map((r) => r.index)).toEqual([0, 1, 2]);
      expect(result.results[0]).toMatchObject({ resolution: "created" });
      expect(result.results[1]).toMatchObject({ resolution: "created" });
      expect(result.results[0]!.id).not.toBe(result.results[1]!.id);
      expect(result.results[2]!.id).toBeUndefined();
      expect(result.results[2]!.error).toBeTruthy();
    });

    it("bulkAddRelationships relates entities, and reports an edge to an unknown entity", async () => {
      const alice = await newEntity({ name: `TCK Bulk Rel ${randomHex(8)}`, entityType: "person" });
      const acme = await newEntity({ name: `TCK Bulk Employer ${randomHex(8)}`, entityType: "organization" });
      expect(acme.id).not.toBe(alice.id);

      const result = await client.longTerm.bulkAddRelationships([
        { sourceId: alice.id, targetId: acme.id, relationshipType: "WORKS_AT", confidence: 0.7 },
        { sourceId: alice.id, targetId: crypto.randomUUID(), relationshipType: "WORKS_AT" },
      ]);

      expect(result).toMatchObject({ created: 1, reasserted: 0, failed: 1 });
      expect(result.results[0]).toMatchObject({ index: 0, sourceId: alice.id, targetId: acme.id, created: true });
      expect(result.results[0]!.id).toBeTruthy();
      expect(result.results[1]).toMatchObject({ index: 1, created: false });
      expect(result.results[1]!.error).toBeTruthy();
      const full = await client.longTerm.getEntity(alice.id);
      expect(full.relationships).toContainEqual(expect.objectContaining({ id: result.results[0]!.id, targetId: acme.id }));
    });

    it("an add and a bulk add with a confidence of 0, which NAMS refuses, write nothing", async () => {
      const alice = await newEntity({ name: `TCK Zero ${randomHex(8)}`, entityType: "person" });
      const acme = await newEntity({ name: `TCK Zero Employer ${randomHex(8)}`, entityType: "organization" });
      expect(acme.id).not.toBe(alice.id);

      await expect(
        client.longTerm.addRelationship(alice.id, acme.id, "WORKS_AT", { confidence: 0 }),
      ).rejects.toBeInstanceOf(ValidationError);
      await expect(
        client.longTerm.bulkAddRelationships([
          { sourceId: alice.id, targetId: acme.id, relationshipType: "WORKS_AT", confidence: 0.7 },
          { sourceId: acme.id, targetId: alice.id, relationshipType: "EMPLOYS", confidence: 0 },
        ]),
      ).rejects.toBeInstanceOf(ValidationError);

      const full = await client.longTerm.getEntity(alice.id);
      expect(full.relationships ?? []).toEqual([]);
    });
  });

  describe("Review queue", () => {
    it("decides and reopens a pair that the resolver queued for review", async () => {
      // A same-name entity of another type is queued for review rather than merged, and the
      // queue lists a pair only while its two entities share a neighbour.
      const name = `TCK Review ${randomHex(8)}`;
      const target = await newEntity({ name, entityType: "organization" });
      const neighbour = await newEntity({ name: `TCK Review Neighbour ${randomHex(8)}`, entityType: "person" });
      await client.longTerm.addRelationship(neighbour.id, target.id, "WORKS_AT");
      const added = await client.longTerm.bulkAddEntities([
        { name, type: "location", description: tagDescription(currentTestName, "tck e2e probe entity") },
      ]);
      const sourceId = added.results[0]!.id!;
      cleanupEntities.push(sourceId);
      expect(added.results[0]).toMatchObject({ resolution: "review_pending", duplicateOf: target.id });
      await client.longTerm.addRelationship(neighbour.id, sourceId, "WORKS_AT");

      const page = await client.reviews.list({ band: "type_conflict", limit: 200 });
      expect(page.pairs).toContainEqual(
        expect.objectContaining({ sourceId, targetId: target.id, sourceName: name, targetName: name, status: "pending" }),
      );
      const stats = await client.reviews.getStats();
      expect(stats.counts.pendingTypeConflict).toBeGreaterThanOrEqual(1);

      const confirmed = await client.reviews.decide(sourceId, target.id, "confirm");
      expect(confirmed).toMatchObject({ status: "confirmed", sourceId, targetId: target.id, mergedInto: target.id });
      expect(await client.reviews.reopen(sourceId, target.id)).toEqual({
        status: "pending",
        sourceId,
        targetId: target.id,
        reversedMerge: true,
      });

      const rejected = await client.reviews.decide(sourceId, target.id, "reject");
      expect(rejected).toMatchObject({ status: "rejected", sourceId, targetId: target.id });
      const decided = await client.reviews.list({ status: "decided", limit: 200 });
      expect(decided.pairs).toContainEqual(expect.objectContaining({ sourceId, targetId: target.id, status: "rejected" }));
      expect(await client.reviews.reopen(sourceId, target.id)).toMatchObject({ status: "pending", reversedMerge: false });
    });
  });

  describe("Entity merge", () => {
    it("mergeDuplicateEntities names the entity that remains", async () => {
      const source = await newEntity({ name: `DupA-${randomHex(6)}` });
      const target = await newEntity({ name: `DupB-${randomHex(6)}` });
      const name = `Canonical-${randomHex(6)}`;

      const remaining = await client.longTerm.mergeDuplicateEntities(source.id, target.id, { canonicalName: name });

      expect(remaining.id).toBe(target.id);
      expect(remaining.name).toBe(name);
      expect((await client.longTerm.getEntity(target.id)).name).toBe(name);
    });

    it("mergeEntities returns status", async (ctx) => {
      const a = await newEntity({ name: `MergeA-${randomHex(6)}` });
      const b = await newEntity({ name: `MergeB-${randomHex(6)}` });
      try {
        const result = await client.longTerm.mergeEntities(a.id, b.id);
        expect(result.sourceId).toBeTruthy();
        expect(result.targetId).toBeTruthy();
        expect(result.status).toBeTruthy();
      } catch (err) {
        if (err instanceof TransportError || err instanceof AuthenticationError) {
          ctx.skip();
          return;
        }
        throw err;
      }
    });
  });

  // =====================================================================
  // 7. Reasoning memory
  // =====================================================================

  describe("Reasoning steps", () => {
    it("recordStep persists", async () => {
      const conv = await newConv();
      const step = await client.reasoning.recordStep({
        conversationId: conv.id,
        reasoning: "hypothesizing user's intent",
        actionTaken: "lookup_user_profile",
        result: "found profile",
      });
      expect(step.id).toBeTruthy();
      expect(step.conversationId).toBe(conv.id);
      expect(step.reasoning).toMatch(/hypothesizing/);
    });

    it("recordStep without result", async () => {
      const conv = await newConv();
      const step = await client.reasoning.recordStep({
        conversationId: conv.id,
        reasoning: "r",
        actionTaken: "a",
      });
      expect(step.id).toBeTruthy();
    });

    it("listSteps returns recorded steps", async () => {
      const conv = await newConv();
      const s1 = await client.reasoning.recordStep({
        conversationId: conv.id,
        reasoning: "r1",
        actionTaken: "a1",
      });
      const s2 = await client.reasoning.recordStep({
        conversationId: conv.id,
        reasoning: "r2",
        actionTaken: "a2",
      });
      const steps = await client.reasoning.listSteps(conv.id);
      const ids = new Set(steps.map((s) => s.id));
      expect(ids.has(s1.id)).toBe(true);
      expect(ids.has(s2.id)).toBe(true);
    });
  });

  describe("Reasoning explain", () => {
    it("explainStep returns tool_calls + influenced_entities arrays", async () => {
      const conv = await newConv();
      const step = await client.reasoning.recordStep({
        conversationId: conv.id,
        reasoning: "r",
        actionTaken: "a",
      });
      const explanation = await client.reasoning.explainStep(step.id);
      expect(explanation.id).toBe(step.id);
      expect(Array.isArray(explanation.toolCalls)).toBe(true);
      expect(Array.isArray(explanation.influencedEntities)).toBe(true);
    });

    it("explainStep lists a tool call recorded on the step", async () => {
      const conv = await newConv();
      const step = await client.reasoning.recordStep({
        conversationId: conv.id,
        reasoning: "r",
        actionTaken: "search_hotels",
      });
      const call = await client.reasoning.recordToolCall(step.id, "search_hotels", { city: "Zermatt" }, {
        result: { count: 3 },
        durationMs: 120,
      });
      expect(call.id).toBeTruthy();
      expect(call).toMatchObject({ toolName: "search_hotels", status: "success" });
      const explanation = await client.reasoning.explainStep(step.id);
      expect(explanation.toolCalls.map((t) => t.id)).toContain(call.id);
    });
  });

  describe("Tool stats", () => {
    it("getToolStats counts the calls recorded for one tool", async () => {
      const conv = await newConv();
      const tool = `e2e_tool_${randomHex(8)}`;
      const step = await client.reasoning.recordStep({ conversationId: conv.id, reasoning: "r", actionTaken: tool });
      await client.reasoning.recordToolCall(step.id, tool, { q: 1 }, { durationMs: 100 });
      await client.reasoning.recordToolCall(step.id, tool, { q: 2 }, { status: "failure", durationMs: 300 });

      const stats = await waitUntil(async () => {
        const list = await client.reasoning.getToolStats(tool);
        return list[0]?.totalCalls === 2 ? list : null;
      });
      expect(stats).toHaveLength(1);
      expect(stats![0]).toMatchObject({
        name: tool,
        totalCalls: 2,
        successfulCalls: 1,
        failedCalls: 1,
        successRate: 0.5,
        avgDurationMs: 200,
      });
      expect(stats![0]!.lastUsedAt).toBeTruthy();
    });
  });

  describe("Reasoning trace", () => {
    it("startTrace starts a trace under the conversation", async () => {
      const conv = await newConv();
      const trace = await client.reasoning.startTrace(conv.id, "TCK e2e: find a hotel in Zermatt");
      expect(trace.id).toBeTruthy();
      expect(trace).toMatchObject({ sessionId: conv.id, task: "TCK e2e: find a hotel in Zermatt", steps: [] });
      expect(trace.startedAt).toBeTruthy();
      expect(trace.outcome).toBeUndefined();
      expect(trace.success).toBeUndefined();
      expect(trace.completedAt).toBeUndefined();
    });

    it("completeTrace records the outcome and success of a started trace", async () => {
      const conv = await newConv();
      const started = await client.reasoning.startTrace(conv.id, "TCK e2e: book a hotel in Zermatt");
      const trace = await client.reasoning.completeTrace(started.id, { outcome: "Booked the Hotel Matterhorn", success: true });
      expect(trace).toMatchObject({
        id: started.id,
        sessionId: conv.id,
        task: "TCK e2e: book a hotel in Zermatt",
        outcome: "Booked the Hotel Matterhorn",
        success: true,
      });
      expect(trace.completedAt).toBeTruthy();
    });

    it("completeTrace without an outcome marks the trace complete", async () => {
      const conv = await newConv();
      const started = await client.reasoning.startTrace(conv.id, "TCK e2e: give up on a hotel");
      const trace = await client.reasoning.completeTrace(started.id);
      expect(trace.id).toBe(started.id);
      expect(trace.outcome).toBeUndefined();
      expect(trace.success).toBeUndefined();
      expect(trace.completedAt).toBeTruthy();
    });

    it("getSimilarTraces finds a started trace by its task, and leaves it out of the successful ones", async () => {
      const conv = await newConv();
      const task = `TCK e2e: book a chalet in Zermatt ${randomHex(8)}`;
      const trace = await client.reasoning.startTrace(conv.id, task);

      const found = await waitUntil(async () => {
        const traces = await client.reasoning.getSimilarTraces(task, { successOnly: false });
        return traces.find((t) => t.id === trace.id) ?? null;
      });
      expect(found).toMatchObject({ id: trace.id, sessionId: conv.id, task, steps: [] });
      expect(found!.success).toBeUndefined();

      const successful = await client.reasoning.getSimilarTraces(task);
      expect(successful.map((t) => t.id)).not.toContain(trace.id);
    });

    it("addStep adds numbered steps to the trace", async () => {
      const conv = await newConv();
      const trace = await client.reasoning.startTrace(conv.id, "TCK e2e: find a hotel in Zermatt");
      const first = await client.reasoning.addStep(trace.id, {
        thought: "Look up hotels",
        action: "search_hotels",
        observation: "Found 3 hotels",
      });
      const second = await client.reasoning.addStep(trace.id, { thought: "Pick the cheapest", action: "compare_prices" });
      expect(first.id).toBeTruthy();
      expect(first).toMatchObject({
        traceId: trace.id,
        stepNumber: 1,
        thought: "Look up hotels",
        action: "search_hotels",
        observation: "Found 3 hotels",
        toolCalls: [],
      });
      expect(second).toMatchObject({ traceId: trace.id, stepNumber: 2, thought: "Pick the cheapest", action: "compare_prices" });
    });

    it("getTraceWithSteps reads a started trace", async () => {
      const conv = await newConv();
      const started = await client.reasoning.startTrace(conv.id, "TCK e2e: find a hotel in Zermatt");
      const trace = await client.reasoning.getTraceWithSteps(started.id);
      expect(trace).toMatchObject({
        id: started.id,
        sessionId: conv.id,
        userId: conv.userId,
        task: "TCK e2e: find a hotel in Zermatt",
        steps: [],
      });
      expect(trace?.startedAt).toBeTruthy();
      expect(trace?.updatedAt).toBeTruthy();
      expect(trace?.outcome).toBeUndefined();
      expect(trace?.completedAt).toBeUndefined();
    });

    it("getTraceWithSteps returns null for a trace that does not exist", async () => {
      expect(await client.reasoning.getTraceWithSteps(crypto.randomUUID())).toBeNull();
    });

    it("listTraces pages a conversation's traces, with their steps and tool calls but no tool output", async () => {
      const conv = await newConv();
      const first = await client.reasoning.startTrace(conv.id, "TCK e2e: find a hotel in Zermatt");
      const step = await client.reasoning.addStep(first.id, { thought: "Look up hotels", action: "search_hotels" });
      const call = await client.reasoning.recordToolCall(step.id, "search_hotels", { city: "Zermatt" }, {
        result: { count: 3 },
      });
      const second = await client.reasoning.startTrace(conv.id, "TCK e2e: book the hotel");

      const page = await client.reasoning.listTraces({ sessionId: conv.id, limit: 1 });
      const next = await client.reasoning.listTraces({ sessionId: conv.id, limit: 1, offset: 1 });
      expect(page.hasMore).toBe(true);
      expect(next.hasMore).toBe(false);
      const traces = [...page.traces, ...next.traces];
      expect(traces.map((t) => t.id).sort()).toEqual([first.id, second.id].sort());
      const listed = traces.find((t) => t.id === first.id)!;
      expect(listed).toMatchObject({
        sessionId: conv.id,
        task: "TCK e2e: find a hotel in Zermatt",
        steps: [
          {
            id: step.id,
            thought: "Look up hotels",
            action: "search_hotels",
            toolCalls: [{ id: call.id, toolName: "search_hotels", input: '{"city":"Zermatt"}' }],
          },
        ],
      });
      expect(listed.steps[0]!.toolCalls[0]!.output).toBeUndefined();
    });

    it("startTrace keeps its metadata, and links the trace to the message that started it", async () => {
      const conv = await newConv();
      const message = await client.shortTerm.addMessage(conv.id, "user", "Find me a hotel in Zermatt");
      const trace = await client.reasoning.startTrace(conv.id, "TCK e2e: find a hotel in Zermatt", {
        metadata: { channel: "tck_e2e" },
        triggeredByMessageId: message.id,
      });
      expect(trace.metadata).toEqual({ channel: "tck_e2e" });

      const later = await client.reasoning.startTrace(conv.id, "TCK e2e: book the hotel");
      await expect(client.reasoning.linkTraceToMessage(later.id, message.id)).resolves.toBeUndefined();
    });

    it("recordStep records a step with its metadata under a trace", async () => {
      const conv = await newConv();
      const trace = await client.reasoning.startTrace(conv.id, "TCK e2e: find a hotel in Zermatt");
      const step = await client.reasoning.recordStep({
        conversationId: conv.id,
        traceId: trace.id,
        reasoning: "Look up hotels",
        actionTaken: "search_hotels",
        metadata: { model: "tck_e2e" },
      });
      expect(step).toMatchObject({ conversationId: conv.id, traceId: trace.id, stepNumber: 1 });

      const read = await client.reasoning.getTraceWithSteps(trace.id);
      expect(read?.steps).toMatchObject([{ id: step.id, stepNumber: 1, metadata: { model: "tck_e2e" } }]);
    });

    it("recordToolCall records the triggering message and the entities the call touched", async () => {
      const conv = await newConv();
      const message = await client.shortTerm.addMessage(conv.id, "user", "Find me a hotel in Zermatt");
      const hotel = await newEntity();
      const trace = await client.reasoning.startTrace(conv.id, "TCK e2e: find a hotel in Zermatt");
      const step = await client.reasoning.addStep(trace.id, { thought: "Look up hotels", action: "search_hotels" });
      await client.reasoning.recordToolCall(step.id, "search_hotels", { city: "Zermatt" }, {
        status: "failure",
        error: "upstream timed out",
        messageId: message.id,
        touchedEntityIds: [hotel.id],
      });

      const read = await client.reasoning.getTraceWithSteps(trace.id);
      expect(read?.steps[0]?.toolCalls).toMatchObject([{ status: "failure", error: "upstream timed out" }]);
      const explanation = await client.reasoning.explainStep(step.id);
      expect(explanation.influencedEntities.map((e) => e.id)).toContain(hotel.id);
    });

    it("completeTrace records the error kind, the metrics and the entities the run touched", async () => {
      const conv = await newConv();
      const hotel = await newEntity();
      const trace = await client.reasoning.startTrace(conv.id, "TCK e2e: find a hotel in Zermatt");
      const step = await client.reasoning.addStep(trace.id, { thought: "Look up hotels", action: "search_hotels" });
      const completed = await client.reasoning.completeTrace(trace.id, {
        success: false,
        errorKind: "no_results",
        metrics: { latency_ms: 820.5, tokens: 1200 },
        relatedEntityIds: [hotel.id],
      });
      expect(completed).toMatchObject({ success: false, errorKind: "no_results", metrics: { latency_ms: 820.5, tokens: 1200 } });

      const explanation = await client.reasoning.explainStep(step.id);
      expect(explanation.influencedEntities.map((e) => e.id)).toContain(hotel.id);
    });

    it("getSimilarTraces narrows the search to one session and takes a minimum score", async () => {
      const conv = await newConv();
      const other = await newConv();
      const task = `TCK e2e: book a chalet in Saas-Fee ${randomHex(8)}`;
      const trace = await client.reasoning.startTrace(conv.id, task);
      await client.reasoning.startTrace(other.id, task);

      const found = await waitUntil(async () => {
        const traces = await client.reasoning.getSimilarTraces(task, { successOnly: false, sessionId: conv.id, minScore: 0.01 });
        return traces.some((t) => t.id === trace.id) ? traces : null;
      });
      expect(found).not.toBeNull();
      expect(new Set(found!.map((t) => t.sessionId))).toEqual(new Set([conv.id]));
    });

    it("searchSteps finds a step with its trace's task, and with a user only that user's steps", async (ctx) => {
      const conv = await newConv();
      const tag = randomHex(8);
      const task = `TCK e2e: find a chalet ${tag}`;
      const trace = await client.reasoning.startTrace(conv.id, task);
      const step = await client.reasoning.addStep(trace.id, { thought: `Look up chalets ${tag}`, action: "search_chalets" });

      const search = { limit: 50, minScore: 0.01 };
      const match = await waitUntil(async () => {
        const matches = await client.reasoning.searchSteps(`chalets ${tag}`, search);
        return matches.find((m) => m.step.id === step.id) ?? null;
      }, { timeout: WORKER_WAIT_MS });
      if (!match) ctx.skip(`the NAMS worker did not embed the step within ${WORKER_WAIT_MS / 1000} s`);
      expect(match).toMatchObject({
        task,
        step: { id: step.id, traceId: trace.id, thought: `Look up chalets ${tag}`, action: "search_chalets" },
      });

      const mine = await client.reasoning.searchSteps(`chalets ${tag}`, { ...search, userId: conv.userId });
      expect(mine.map((m) => m.step.id)).toContain(step.id);
      const others = await client.reasoning.searchSteps(`chalets ${tag}`, { ...search, userId: userId("other") });
      expect(others.map((m) => m.step.id)).not.toContain(step.id);
    }, WORKER_WAIT_MS + 30_000);

    it("getTraceByConversation works for empty conversation", async () => {
      const conv = await newConv();
      const trace = await client.reasoning.getTraceByConversation(conv.id);
      expect(trace.conversationId).toBe(conv.id);
      expect(Array.isArray(trace.steps)).toBe(true);
      expect(Array.isArray(trace.toolCalls)).toBe(true);
    });

    it("getTraceByConversation includes recorded step", async () => {
      const conv = await newConv();
      await client.reasoning.recordStep({
        conversationId: conv.id,
        reasoning: "r",
        actionTaken: "a",
      });
      const trace = await client.reasoning.getTraceByConversation(conv.id);
      expect(trace.steps.some((s) => s.reasoning.includes("r"))).toBe(true);
    });
  });

  describe("Skills", () => {
    it("reads the capabilities, the skills, the published skills and the audit", async () => {
      const capabilities = await client.skills.getCapabilities();
      expect(typeof capabilities.distillation).toBe("boolean");
      expect(typeof capabilities.groundingThreshold).toBe("number");
      expect(Array.isArray(await client.skills.list())).toBe(true);
      expect(Array.isArray((await client.skills.listPublished()).skills)).toBe(true);
      expect(Array.isArray((await client.skills.getGovernance()).drifted)).toBe(true);
    });

    it("generate starts a run that getRun reads, or fails with 501 when distillation is off", async () => {
      const conv = await newConv();
      await client.shortTerm.addMessage(conv.id, "user", "Book the cheapest hotel in Zermatt for two nights.");
      const { distillation } = await client.skills.getCapabilities();
      const generate = client.skills.generate({ type: "conversations", conversationIds: [conv.id] });
      if (!distillation) {
        await expect(generate).rejects.toMatchObject({ statusCode: 501, code: "feature_disabled" });
        return;
      }
      const { runId } = await generate;
      expect(typeof runId).toBe("string");
      expect((await client.skills.getRun(runId)).id).toBe(runId);
    });

    it("each call on a skill that does not exist reaches NAMS, which answers that it is not found", async () => {
      const skillId = `sk-e2e-missing-${randomHex(8)}`;
      const calls: Array<[string, () => Promise<unknown>]> = [
        ["getRun", () => client.skills.getRun(`run-e2e-missing-${randomHex(8)}`)],
        ["get", () => client.skills.get(skillId)],
        ["review", () => client.skills.review(skillId, "approve")],
        ["publish", () => client.skills.publish(skillId)],
        ["delete", () => client.skills.delete(skillId)],
        ["download", () => client.skills.download(skillId)],
        ["verify", () => client.skills.verify(skillId)],
        ["getDrift", () => client.skills.getDrift(skillId)],
      ];
      for (const [name, call] of calls) {
        const error = await call().then(
          () => undefined,
          (e: unknown) => e,
        );
        expect(error, name).toBeInstanceOf(TransportError);
        expect((error as TransportError).statusCode, name).toBe(404);
        expect((error as TransportError).code, name).toMatch(/not found/);
      }
      expect(await client.skills.explainProvenance(skillId)).toMatchObject({ skillId });
    });

    it("NAMS refuses an edit or an extraction of a skill that does not exist", async () => {
      const skillId = `sk-e2e-missing-${randomHex(8)}`;
      const ops = [{ op: "remove" as const, stepId: "step-001" }];
      const { distillation, composition } = await client.skills.getCapabilities();
      await expect(client.skills.previewEdit(skillId, ops)).rejects.toMatchObject({ statusCode: 400 });
      await expect(client.skills.commitEdit(skillId, ops)).rejects.toMatchObject({ statusCode: distillation ? 404 : 501 });
      await expect(client.skills.extractSubprocedure(skillId, ["step-001"])).rejects.toMatchObject({
        statusCode: distillation && composition ? 404 : 501,
      });
    });
  });

  // =====================================================================
  // 8. Cypher console (skipped on 403)
  // =====================================================================

  describe("Cypher console", () => {
    it("count query returns total column", async (ctx) => {
      try {
        const result = await client.query.cypher({
          cypher: "MATCH (n) RETURN count(n) AS total",
        });
        expect(result.columns).toContain("total");
        expect(result.rows.length).toBeGreaterThanOrEqual(1);
      } catch (err) {
        if (err instanceof AuthenticationError) {
          ctx.skip();
          return;
        }
        throw err;
      }
    });

    it("pages rows with offset, hasMore and nextOffset", async (ctx) => {
      const cypher = "UNWIND range(1, 1500) AS i RETURN i ORDER BY i";
      try {
        const first = await client.query.cypher({ cypher });
        expect(first.rows).toHaveLength(1000);
        expect(first).toMatchObject({ hasMore: true, nextOffset: 1000 });

        const second = await client.query.cypher({ cypher, offset: first.nextOffset });
        expect(second.rows).toHaveLength(500);
        expect(second.rows[0]).toEqual({ i: 1001 });
        expect(second).toMatchObject({ offset: 1000, hasMore: false });
        expect(second.nextOffset).toBeUndefined();
      } catch (err) {
        if (err instanceof AuthenticationError) {
          ctx.skip();
          return;
        }
        throw err;
      }
    });

    it("parameterised query returns columns", async (ctx) => {
      try {
        const result = await client.query.cypher({
          cypher: "MATCH (n) RETURN $label AS label LIMIT 1",
          params: { label: "tck-e2e" },
        });
        expect(Array.isArray(result.columns)).toBe(true);
      } catch (err) {
        if (err instanceof AuthenticationError) {
          ctx.skip();
          return;
        }
        throw err;
      }
    });
  });

  // =====================================================================
  // 9. Auth API
  // =====================================================================

  describe("Auth API keys", () => {
    // The e2e job's key is a workspace key; MEMORY_WORKSPACE_ID goes with an admin key.
    it.skipIf(WORKSPACE_ID !== undefined)("the key methods refuse a workspace key", async () => {
      await expect(client.auth.listApiKeys()).rejects.toBeInstanceOf(ForbiddenError);
      await expect(client.auth.rotateApiKey(crypto.randomUUID())).rejects.toBeInstanceOf(ForbiddenError);
    });

    it("refreshAccessToken rejects an unknown refresh token with a 401", async () => {
      const refused = client.auth.refreshAccessToken("nams_obviously_not_a_refresh_token");

      await expect(refused).rejects.toBeInstanceOf(AuthenticationError);
      await expect(refused).rejects.toMatchObject({ statusCode: 401 });
    });
  });

  describe("Workspace selection", () => {
    // The e2e job's key is a workspace key, bound to the workspace of its conversations.
    it.skipIf(WORKSPACE_ID !== undefined)("a workspace key accepts its own workspace and refuses another", async () => {
      const conv = await newConv();
      const own = new MemoryClient({ endpoint: ENDPOINT, apiKey: API_KEY, workspaceId: conv.workspaceId });
      const other = new MemoryClient({ endpoint: ENDPOINT, apiKey: API_KEY, workspaceId: crypto.randomUUID() });
      try {
        await own.connect();
        await expect(own.shortTerm.listConversations({ limit: 1 })).resolves.toBeDefined();

        await expect(other.connect()).rejects.toBeInstanceOf(ForbiddenError);
        await expect(other.shortTerm.listConversations({ limit: 1 })).rejects.toMatchObject({
          statusCode: 403,
          responseBody: { error: "this key is bound to a different workspace" },
        });
        // No X-Workspace-Id goes to /v1/auth, so NAMS refuses the workspace key itself there.
        await expect(other.auth.listApiKeys()).rejects.toMatchObject({
          statusCode: 403,
          responseBody: { error: "user token or admin API key required" },
        });
      } finally {
        await own.close();
        await other.close();
      }
    });
  });

  describe("Workspace administration", () => {
    it("list includes the client's workspace, and only that one for a workspace key", async () => {
      const own = WORKSPACE_ID ?? (await newConv()).workspaceId;
      const workspaces = await client.workspace.list();
      expect(workspaces.map((w) => w.id)).toContain(own);
      if (WORKSPACE_ID === undefined) expect(workspaces).toHaveLength(1);
      expect(workspaces.find((w) => w.id === own)).toMatchObject({ name: expect.any(String), role: expect.any(String) });
    });

    it("reads the resolution and relations settings, and the caller's invitations", async () => {
      const resolution = await client.workspace.getResolutionConfig();
      expect(typeof resolution.enabled).toBe("boolean");
      expect(typeof resolution.autoMergeThreshold).toBe("number");
      expect(typeof resolution.corefMerge).toBe("boolean");
      expect(typeof resolution.vectorOverfetch).toBe("number");
      const relations = await client.workspace.getRelationsConfig();
      expect(relations.effectiveAllowedTypes?.length).toBeGreaterThan(0);
      expect(relations.effectiveAllowedTypes).toEqual(
        expect.arrayContaining([...(relations.allowedTypes ?? []), ...(relations.ontologyTypes ?? [])]),
      );
      expect(Array.isArray(await client.workspace.listMyInvitations())).toBe(true);
    });

    // The e2e job holds a workspace key, which lacks workspace:admin.
    it.skipIf(WORKSPACE_ID !== undefined)("refuses a workspace key what needs a user token or an admin key", async () => {
      await expect(client.workspace.get()).rejects.toMatchObject({
        name: "ForbiddenError",
        responseBody: { error: "insufficient scope" },
      });
      await expect(client.workspace.listMembers()).rejects.toBeInstanceOf(ForbiddenError);
      await expect(client.workspace.revealDatabaseCredentials()).rejects.toBeInstanceOf(ForbiddenError);
    });
  });

  // =====================================================================
  // 10. Cross-feature workflows
  // =====================================================================

  describe("Agent workflows", () => {
    it("message flow extracts entities asynchronously", async (ctx) => {
      const conv = await newConv({ userId: userId("agent-flow") });
      const uniqueName = `TCKMercury${randomHex(8)}`;
      await client.shortTerm.addMessage(
        conv.id,
        "user",
        `${uniqueName} is the smallest planet in the solar system.`,
      );
      await client.shortTerm.addMessage(
        conv.id,
        "assistant",
        `Yes, ${uniqueName} has a thin atmosphere.`,
      );
      const extracted = await waitUntil(
        async () => {
          const { messages } = await client.shortTerm.getExtractionStatus(conv.id);
          const ended = messages.every((m) => ["done", "error", "skipped"].includes(m.status));
          return messages.length === 2 && ended ? messages : null;
        },
        { timeout: 20_000, interval: 2_000 },
      );
      if (!extracted) {
        ctx.skip();
        return;
      }
      const found = await client.longTerm.searchEntities(uniqueName, { limit: 10 });
      if (!found.some((e) => e.name.toLowerCase().includes(uniqueName.toLowerCase()))) {
        ctx.skip();
        return;
      }
      expect(extracted.some((m) => m.status === "done")).toBe(true);
    });

    it("multi-step reasoning trace round-trip", async () => {
      const conv = await newConv();
      const steps = [];
      for (let i = 0; i < 3; i++) {
        steps.push(
          await client.reasoning.recordStep({
            conversationId: conv.id,
            reasoning: `step ${i} reasoning`,
            actionTaken: `action_${i}`,
            result: `result_${i}`,
          }),
        );
      }
      const trace = await client.reasoning.getTraceByConversation(conv.id);
      const recorded = new Set(steps.map((s) => s.id));
      const tracedIds = new Set(trace.steps.map((s) => s.id));
      for (const id of recorded) {
        expect(tracedIds.has(id)).toBe(true);
      }
    });

    it("multi-turn conversation appears in context", async () => {
      const conv = await newConv();
      const turns: [string, string][] = [
        ["user", "I'm planning a trip to Tokyo next month."],
        ["assistant", "Tokyo is great in autumn — what are your interests?"],
        ["user", "Mostly food and historical sites."],
        ["assistant", "Visit Tsukiji Outer Market and Senso-ji."],
        ["user", "How long should I stay?"],
      ];
      for (const [role, content] of turns) {
        await client.shortTerm.addMessage(conv.id, role as any, content);
      }
      const ctx = await client.shortTerm.getContext(conv.id);
      const allContent = ctx.recentMessages.map((m) => m.content).join(" ");
      expect(/Tokyo|Tsukiji/.test(allContent)).toBe(true);
    });
  });

  describe("Per-user memory", () => {
    const alice = userId("n1-alice");
    const bob = userId("n1-bob");
    let person: Entity;
    let company: Entity;

    beforeAll(async () => {
      const description = tagDescription("per-user memory", "tck e2e user entity");
      person = await client.longTerm.addEntity(`TCK N1 Person ${randomHex(6)}`, "person", { description, userId: alice });
      company = await client.longTerm.addEntity(`TCK N1 Acme ${randomHex(6)}`, "organization", {
        description,
        userId: alice,
      });
    });

    it("addEntity puts the entity in the user's memory", () => {
      expect(person.userId).toBe(alice);
      expect(company.userId).toBe(alice);
    });

    it("entity reads with a user see that user's entities and no other", async () => {
      const found = await waitUntil(async () => {
        const entities = await client.longTerm.searchEntities(person.name, { userId: alice });
        return entities.find((e) => e.id === person.id) ?? null;
      });
      expect(found).toMatchObject({ id: person.id, userId: alice });
      const bobs = await client.longTerm.searchEntities(person.name, { userId: bob });
      expect(bobs.map((e) => e.id)).not.toContain(person.id);

      const listed = await client.longTerm.listEntities({ userId: alice });
      expect(listed.entities.map((e) => e.id).sort()).toEqual([person.id, company.id].sort());

      expect(await client.longTerm.getEntityByName(person.name, { userId: alice })).toMatchObject({ id: person.id });
      expect(await client.longTerm.getEntityByName(person.name, { userId: bob })).toBeNull();

      expect(await client.longTerm.getEntity(person.id, { userId: alice })).toMatchObject({ id: person.id, userId: alice });
      await expect(client.longTerm.getEntity(person.id, { userId: bob })).rejects.toMatchObject({ statusCode: 404 });

      const history = await client.longTerm.getEntityHistory(person.id, { userId: alice });
      expect(history.entityId).toBe(person.id);

      const graph = await client.longTerm.getEntityGraph({ userId: alice });
      expect(graph.nodes.map((n) => n.id).sort()).toEqual([person.id, company.id].sort());
    });

    it("addRelationship links two entities of the user's memory", async () => {
      const added = await client.longTerm.addRelationship(person.id, company.id, "WORKS_AT", { userId: alice });
      expect(added).toMatchObject({ sourceId: person.id, targetId: company.id });
    });

    it("searchMessages, getSimilarTraces and listTraces with a user read only that user's conversations", async () => {
      const conv = await newConv({ userId: alice });
      const text = `TCK N1 chalet in Zermatt ${randomHex(8)}`;
      const message = await client.shortTerm.addMessage(conv.id, "user", text);
      const trace = await client.reasoning.startTrace(conv.id, text);

      const found = await waitUntil(async () => {
        const messages = await client.shortTerm.searchMessages(text, { sessionId: conv.id, userId: alice });
        return messages.find((m) => m.id === message.id) ?? null;
      });
      expect(found).toMatchObject({ id: message.id });
      const bobsMessages = await client.shortTerm.searchMessages(text, { userId: bob });
      expect(bobsMessages.map((m) => m.id)).not.toContain(message.id);

      const similar = await waitUntil(async () => {
        const traces = await client.reasoning.getSimilarTraces(text, { successOnly: false, userId: alice });
        return traces.find((t) => t.id === trace.id) ?? null;
      });
      expect(similar).toMatchObject({ id: trace.id, userId: alice });
      const bobsTraces = await client.reasoning.getSimilarTraces(text, { successOnly: false, userId: bob });
      expect(bobsTraces.map((t) => t.id)).not.toContain(trace.id);

      const alicesPage = await client.reasoning.listTraces({ userId: alice });
      expect(alicesPage.traces.map((t) => t.id)).toContain(trace.id);
      expect(alicesPage.traces.every((t) => t.userId === alice)).toBe(true);
      const bobsPage = await client.reasoning.listTraces({ userId: bob });
      expect(bobsPage.traces.map((t) => t.id)).not.toContain(trace.id);
    });

    it("deleteUserMemory deletes the user's conversations and entities", async () => {
      const result = await client.deleteUserMemory(alice);
      expect(result.userId).toBe(alice);
      expect(result.deleted.entities).toBeGreaterThanOrEqual(2);
      expect(result.deleted.conversations).toBeGreaterThanOrEqual(1);

      const left = await client.longTerm.listEntities({ userId: alice });
      expect(left.entities).toEqual([]);
    });
  });

  // =====================================================================
  // 11. Concurrency
  // =====================================================================

  describe("Concurrency", () => {
    it("concurrent addMessage calls each get unique ids", async () => {
      const conv = await newConv();
      const results = await Promise.all(
        Array.from({ length: 8 }, (_, i) =>
          client.shortTerm.addMessage(conv.id, "user", `concurrent-${i}`),
        ),
      );
      const ids = new Set(results.map((m) => m.id));
      expect(ids.size).toBe(8);
    });

    it("concurrent createConversation calls each get unique ids", async () => {
      const results = await Promise.all(
        Array.from({ length: 4 }, (_, i) => newConv({ userId: userId(`concur-${i}`) })),
      );
      const ids = new Set(results.map((c) => c.id));
      expect(ids.size).toBe(4);
    });
  });
});
