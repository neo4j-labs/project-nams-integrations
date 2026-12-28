/**
 * One contract test per method that `contract/coverage.json` maps for
 * TypeScript: the method is called through the REST transport against a local
 * stub, the captured request must be the manifest's operation and match the
 * pinned spec, and the operation's fixture must match the spec and be mapped
 * by the SDK.
 *
 * `gap` marks a known mismatch that a later plan item fixes. The test is then
 * expected to fail, and passes only while the mismatch is there, so the PR
 * that fixes it must remove the marker.
 */

import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { MemoryClient, TransportError, ValidationError } from "../../src/index.js";
import { Contract, Stub, coverage, fixture, type CapturedRequest } from "./harness.js";

const id = (n: number) => `3f2b8c1e-5d4a-4e7b-9c6f-0000000000${String(n).padStart(2, "0")}`;
const CONV = id(1), MSG1 = id(2), MSG2 = id(3), ENT1 = id(11), ENT2 = id(12), ENT3 = id(13), ENT4 = id(14), ENT15 = id(15), ENT16 = id(16), STEP = id(21), TOOL = id(22), TRACE = id(23), TOOL2 = id(24);
const OBS = id(31), REFL = id(32), REFL0 = id(33), KEY = id(41), ONT = id(51), VER = id(52), JOB = id(53), VER0 = id(54), VER3 = id(55);
const REL = id(61), REL2 = id(62), REL3 = id(63), WS = id(71), WS2 = id(72), INV = id(91), INV2 = id(92);
const ALICE = "auth0|65f1c2d4e5f6a7b8c9d0e1f1", IVY = "auth0|65f1c2d4e5f6a7b8c9d0e1f2";
const RUN = `run-${id(81)}`, SKILL = `sk-${RUN}`, SKILL_VERSION = `sv-${RUN}`;
/** The pairId that NAMS computes for the pair ENT4 → ENT1. */
const PAIR = "f7c863dea2d47dfe";
const T1 = "2026-08-26T09:15:30Z";
const T2 = "2026-08-26T09:16:00Z";
const CURSOR = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI3VDEwOjAwOjAwWiJ9";
const NEXT_CURSOR = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI2VDA5OjE2OjAwWiJ9";
/** The cursor of the entity page before the fixture's, and the one that NAMS computes for its last entity. */
const ENTITY_CURSOR = "eyJ2IjoiQWRhIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTAifQ";
const NEXT_ENTITY_CURSOR = "eyJ2IjoiQm9iIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTUifQ";

/** User data that the SDK sends, and that NAMS returns, with its keys as written. */
const SENT_METADATA = { trip_id: "t-1" };
const RETURNED_METADATA = { sourceApp: "docs" };
const SENT_METRICS = { latency_ms: 820.5, tokens: 1200 };
const SENT_PROPERTIES = { home_town: "Bern" };

/** Relation types are user data: their keys go to NAMS and come back as written. */
const RELATION_DESCRIPTIONS = { WORKS_AT: "Employment, current or past", "located-in": "Kept as written" };

const RESOLUTION = {
  enabled: true,
  autoMergeThreshold: 0.92,
  embeddingWeight: 0.6,
  fuzzyWeight: 0.4,
  fuzzyMinScore: 0.5,
  semanticMinScore: 0.55,
  topK: 25,
  typeStrict: true,
};

/** The travel ontology of the ontology fixtures, as the SDK names its fields. */
const TRAVEL = {
  domain: { id: "travel", name: "Travel", description: "Trips and places", tagline: "Go places", emoji: "plane" },
  entityTypes: [
    {
      label: "Hotel",
      poleType: "LOCATION",
      subtype: "Lodging",
      description: "A place to stay",
      color: "#1f77b4",
      icon: "hotel",
      piiSensitive: false,
      properties: [
        { name: "rating", type: "string", required: true, unique: false, enum: ["budget", "standard", "luxury"], pii: false, default: "standard" },
      ],
    },
    { label: "Guest", poleType: "PERSON", piiSensitive: true, properties: [{ name: "email", type: "string", unique: true, pii: true }] },
  ],
  relationships: [
    {
      type: "STAYED_AT",
      source: "Guest",
      target: "Hotel",
      description: "A guest's stay",
      cardinality: "many_to_many",
      properties: [{ name: "since", type: "date" }],
    },
  ],
  extractionAliases: { inn: "Hotel", guesthouse: "Hotel" },
};

/** The same ontology as NAMS spells it. */
const TRAVEL_WIRE = (fixture("GET /v1/ontologies/active").body as { ontology: unknown }).ontology;

const VERSION = {
  id: VER,
  ontologyId: ONT,
  revision: 2,
  message: "Add Guest",
  schemaHash: "sha256:1f2e",
  validationMode: "strict",
  createdBy: "alice",
  createdAt: T1,
  document: TRAVEL,
};

/** The pending types of the pending-type fixtures, the most often seen first. */
const LODGE = { id: "pt_5e0c2a91d4b7", versionId: VER, label: "Lodge", status: "rejected", count: 3, firstSeenEntityId: ENT1, firstSeenAt: "2026-08-26T09:15:30.482Z" };
const HOSTEL = { id: "pt_1c9e4f7a2b6d", versionId: VER0, label: "Hostel", status: "mapped", count: 2, firstSeenEntityId: ENT3, firstSeenAt: "2026-08-25T17:02:11.904Z" };
const CONCIERGE = { id: "pt_8b3f6d1e0a2c", versionId: VER, label: "Concierge", status: "rejected", count: 1, firstSeenEntityId: ENT2, firstSeenAt: "2026-08-26T09:16:00.107Z" };
const PORTER = { id: "pt_e47a0d3c9b1f", versionId: VER0, label: "Porter", status: "pending", count: 1, firstSeenEntityId: ENT4, firstSeenAt: "2026-08-25T17:05:42.319Z" };

const MIGRATION_SPEC = {
  fromVersionId: VER0,
  toVersionId: VER,
  typeMappings: [{ from: "Lodging", to: "Hotel", matchBy: "property", toPole: "Location" }],
  batchSize: 500,
  dryRun: true,
  dedupByName: true,
};

interface Case {
  call: (client: MemoryClient) => Promise<unknown>;
  /** Asserts that the SDK maps the fixture into its result. */
  maps?: (result: any) => void;
  /** Asserts on the body of the first request, beyond the spec. */
  sent?: (body: any) => void;
  /** Asserts on the query of the first request, beyond the spec. */
  query?: (query: Record<string, string>) => void;
  /** The path of the first request, where the spec cannot tell its parameters apart. */
  path?: string;
  gap?: string;
}

const cases: Record<string, Case> = {
  clearAllData: {
    call: (c) => c.clearAllData(),
  },
  deleteUserMemory: {
    call: (c) => c.deleteUserMemory("alice"),
    query: (q) => expect(q).toEqual({ userId: "alice" }),
    maps: (r) =>
      expect(r).toEqual({
        userId: "alice",
        deleted: {
          conversations: 2,
          messages: 7,
          entities: 3,
          relationships: 1,
          aliases: 0,
          observations: 1,
          reflections: 1,
          reasoningTraces: 1,
          agentSteps: 2,
          toolCalls: 1,
        },
      }),
  },

  // Short-term memory
  "shortTerm.addMessage": {
    call: (c) => c.shortTerm.addMessage(CONV, "user", "Find hotels in Zermatt", { metadata: SENT_METADATA }),
    sent: (body) => expect(body.metadata).toEqual(SENT_METADATA),
    maps: (m) =>
      expect(m).toMatchObject({ id: MSG1, role: "user", content: "Find hotels in Zermatt", conversationId: CONV, metadata: RETURNED_METADATA }),
  },
  "shortTerm.getConversation": {
    call: (c) => c.shortTerm.getConversation(CONV, { limit: 2 }),
    query: (q) => expect(q.limit).toBe("2"),
    maps: (conv) => {
      expect(conv.messages.map((m: { id: string }) => m.id)).toEqual([MSG1, MSG2]);
      expect(conv.messages[0]).toMatchObject({ role: "user", timestamp: T1, metadata: RETURNED_METADATA });
      expect(conv.truncated).toBe(true);
    },
  },
  "shortTerm.searchMessages (POST /v1/conversations/{id}/search)": {
    call: (c) => c.shortTerm.searchMessages("hotels", { sessionId: CONV, limit: 5, threshold: 0.5 }),
    maps: (messages) => expect(messages[0]).toMatchObject({ id: MSG1, score: 0.92, metadata: RETURNED_METADATA }),
  },
  "shortTerm.searchMessages (POST /v1/messages/search)": {
    call: (c) => c.shortTerm.searchMessages("hotels", { limit: 5, threshold: 0.5, userId: "alice" }),
    sent: (body) => expect(body).toEqual({ query: "hotels", limit: 5, userId: "alice" }),
    maps: (messages) =>
      expect(messages[0]).toMatchObject({ id: MSG1, conversationId: CONV, score: 0.92, metadata: RETURNED_METADATA }),
  },
  "shortTerm.createConversation": {
    call: (c) => c.shortTerm.createConversation({ userId: "alice", metadata: SENT_METADATA }),
    sent: (body) => expect(body.metadata).toEqual(SENT_METADATA),
    maps: (conv) => expect(conv).toMatchObject({ id: CONV, userId: "alice", workspaceId: WS, metadata: RETURNED_METADATA }),
  },
  "shortTerm.listConversations": {
    call: (c) => c.shortTerm.listConversations({ limit: 1, userId: "alice", cursor: CURSOR }),
    query: (q) => expect(q).toEqual({ limit: "1", userId: "alice", cursor: CURSOR }),
    maps: (page) => {
      expect(page.conversations[0]).toMatchObject({
        id: CONV, userId: "alice", messageCount: 2, title: "Trip to Zermatt", metadata: RETURNED_METADATA,
      });
      expect(page.nextCursor).toBe(NEXT_CURSOR);
    },
  },
  "shortTerm.getConversationMetadata": {
    call: (c) => c.shortTerm.getConversationMetadata(CONV),
    maps: (conv) =>
      expect(conv).toMatchObject({ id: CONV, userId: "alice", workspaceId: WS, createdAt: T1, metadata: RETURNED_METADATA }),
  },
  "shortTerm.deleteConversation": {
    call: (c) => c.shortTerm.deleteConversation(CONV, { purge: "extracted" }),
    query: (q) => expect(q.purge).toBe("extracted"),
    maps: (result) => expect(result).toEqual({ purged: { entities: 4, relationships: 6, aliases: 2 } }),
  },
  "shortTerm.getExtractionStatus": {
    call: (c) => c.shortTerm.getExtractionStatus(CONV),
    maps: (status) =>
      expect(status).toEqual({
        messages: [
          { id: MSG1, role: "user", status: "done", lastRunAt: "2026-08-26T09:15:42.517Z", attempts: 1 },
          {
            id: MSG2,
            role: "assistant",
            status: "error",
            lastRunAt: "2026-08-26T09:16:05.031Z",
            attempts: 2,
            error: "extraction timed out",
          },
        ],
        summary: { done: 1, error: 1 },
      }),
  },
  "shortTerm.getContext": {
    call: (c) => c.shortTerm.getContext(CONV),
    maps: (ctx) => {
      expect(ctx.reflections[0]).toMatchObject({ id: REFL, sourceObsIds: [OBS], supersededById: REFL0 });
      expect(ctx.observations[0]).toMatchObject({ id: OBS, sourceMsgIds: [MSG1, MSG2] });
      expect(ctx.recentMessages[0]).toMatchObject({ id: MSG2, role: "assistant" });
    },
  },
  "shortTerm.bulkAddMessages": {
    call: (c) =>
      c.shortTerm.bulkAddMessages(CONV, [
        { role: "user", content: "Find hotels in Zermatt", metadata: SENT_METADATA },
        { role: "assistant", content: "Here are three hotels." },
      ]),
    sent: (body) => expect(body.messages[0].metadata).toEqual(SENT_METADATA),
    maps: (messages) => {
      expect(messages.map((m: { id: string }) => m.id)).toEqual([MSG1, MSG2]);
      expect(messages[0].metadata).toEqual(RETURNED_METADATA);
    },
  },
  "shortTerm.getObservations": {
    call: (c) => c.shortTerm.getObservations(CONV, { limit: 10 }),
    maps: (list) =>
      expect(list[0]).toMatchObject({ id: OBS, conversationId: CONV, content: "Alice is planning a trip to Zermatt.", sourceMsgIds: [MSG1, MSG2] }),
  },
  "shortTerm.getReflections": {
    call: (c) => c.shortTerm.getReflections(CONV),
    maps: (list) => expect(list[0]).toMatchObject({ id: REFL, conversationId: CONV, sourceObsIds: [OBS], supersededById: REFL0 }),
  },

  // Long-term memory
  "longTerm.addEntity": {
    call: (c) =>
      c.longTerm.addEntity("Alice", "PERSON", { description: "A traveller", properties: SENT_PROPERTIES, userId: "alice" }),
    sent: (body) =>
      expect(body).toEqual({
        name: "Alice",
        type: "PERSON",
        description: "A traveller",
        properties: SENT_PROPERTIES,
        userId: "alice",
      }),
    maps: (e) => {
      expect(e).toMatchObject({ id: ENT1, name: "Alice", type: "PERSON", description: "A traveller", userId: "alice" });
      expect(e.resolution).toBeUndefined();
    },
  },
  "longTerm.searchEntities": {
    call: (c) => c.longTerm.searchEntities("Alice", { type: "PERSON", limit: 5, userId: "alice" }),
    sent: (body) => expect(body).toEqual({ query: "Alice", type: "PERSON", limit: 5, userId: "alice" }),
    maps: (list) => expect(list[0]).toMatchObject({ id: ENT1, name: "Alice", type: "PERSON", confidence: 0.9, userId: "alice" }),
  },
  "longTerm.listEntities": {
    call: (c) =>
      c.longTerm.listEntities({
        type: "PERSON",
        limit: 2,
        sort: "name",
        order: "asc",
        cursor: ENTITY_CURSOR,
        from: new Date("2026-08-01T00:00:00Z"),
        to: new Date("2026-08-31T23:59:59.5Z"),
      }),
    query: (q) =>
      expect(q).toEqual({
        type: "PERSON",
        limit: "2",
        sort: "name",
        order: "asc",
        cursor: ENTITY_CURSOR,
        from: "2026-08-01T00:00:00.000Z",
        to: "2026-08-31T23:59:59.500Z",
      }),
    maps: (page) => {
      expect(page.entities[0]).toMatchObject({ id: ENT1, name: "Alice", createdAt: T1, sourceStage: "extraction", userId: "alice" });
      expect(page.entities[1]).toEqual({
        id: ENT15,
        name: "Bob",
        type: "PERSON",
        description: "",
        createdAt: "2026-08-27T10:00:00Z",
        updatedAt: "2026-08-27T10:00:00Z",
      });
      expect(page).toEqual({ entities: page.entities, nextCursor: NEXT_ENTITY_CURSOR });
    },
  },
  "longTerm.getEntityByName": {
    call: (c) => c.longTerm.getEntityByName("Alice", { type: "PERSON", userId: "alice" }),
    query: (q) => expect(q).toEqual({ name: "Alice", type: "PERSON", userId: "alice" }),
    maps: (e) => expect(e).toMatchObject({ id: ENT1, name: "Alice", type: "PERSON", userId: "alice" }),
  },
  "longTerm.getEntity": {
    call: (c) => c.longTerm.getEntity(ENT1, { userId: "alice" }),
    query: (q) => expect(q).toEqual({ userId: "alice" }),
    maps: (e) => {
      expect(e).toMatchObject({ id: ENT1, name: "Alice", userId: "alice" });
      expect(e.relationships[0]).toMatchObject({ id: REL, type: "VISITED", direction: "out", targetId: ENT2, targetName: "Zermatt" });
    },
  },
  "longTerm.getRelatedEntities": {
    call: (c) =>
      c.longTerm.getRelatedEntities(ENT1, { depth: 3, relationshipType: "knows", limit: 2, userId: "alice" }),
    query: (q) => expect(q).toEqual({ depth: "3", relationshipType: "knows", limit: "2", userId: "alice" }),
    maps: (r) =>
      expect(r).toEqual({
        entities: [
          {
            id: ENT2,
            name: "Zermatt",
            type: "LOCATION",
            description: "A village below the Matterhorn",
            confidence: 0.8,
            sourceStage: "extraction",
            userId: "alice",
            createdAt: T1,
            updatedAt: T2,
            hops: 1,
          },
          { id: ENT3, name: "Gornergrat", type: "LOCATION", description: "", userId: "alice", createdAt: T2, hops: 2 },
        ],
        truncated: true,
      }),
  },
  "longTerm.updateEntity": {
    call: (c) => c.longTerm.updateEntity(ENT1, { name: "Alice Smith", description: "A frequent traveller" }),
    sent: (body) => expect(body).toEqual({ name: "Alice Smith", description: "A frequent traveller" }),
    maps: (e) => expect(e).toMatchObject({ id: ENT1, name: "Alice Smith", description: "A frequent traveller" }),
  },
  "longTerm.deleteEntity": {
    call: (c) => c.longTerm.deleteEntity(ENT1),
  },
  "longTerm.setEntityFeedback": {
    call: (c) => c.longTerm.setEntityFeedback(ENT1, { userScore: 0.9, confirmed: true }),
    maps: (r) => expect(r).toEqual({ id: ENT1, updated: true }),
  },
  "longTerm.getEntityHistory": {
    call: (c) => c.longTerm.getEntityHistory(ENT1, { userId: "alice" }),
    query: (q) => expect(q).toEqual({ userId: "alice" }),
    maps: (h) => {
      expect(h.entityId).toBe(ENT1);
      expect(h.mentions[0]).toMatchObject({ conversationId: CONV, messageId: MSG1, timestamp: T1 });
    },
  },
  "longTerm.mergeEntities": {
    call: (c) => c.longTerm.mergeEntities(ENT2, ENT1),
    maps: (r) => expect(r).toEqual({ sourceId: ENT2, targetId: ENT1, status: "merged" }),
  },
  "longTerm.getEntityGraph": {
    call: (c) =>
      c.longTerm.getEntityGraph({
        limit: 2,
        userId: "alice",
        type: "PERSON",
        from: new Date("2026-08-01T00:00:00Z"),
        to: new Date("2026-08-31T23:59:59.5Z"),
      }),
    query: (q) =>
      expect(q).toEqual({
        limit: "2",
        userId: "alice",
        type: "PERSON",
        from: "2026-08-01T00:00:00.000Z",
        to: "2026-08-31T23:59:59.500Z",
      }),
    maps: (g) =>
      expect(g).toEqual({
        nodes: [
          { id: ENT16, name: "Carol", type: "PERSON" },
          { id: ENT1, name: "Alice", type: "PERSON" },
        ],
        edges: [{ id: REL3, source: ENT1, target: ENT16, type: "KNOWS" }],
        truncated: true,
      }),
  },
  "longTerm.countEntities": {
    call: (c) => c.longTerm.countEntities({ userId: "alice" }),
    query: (q) => expect(q).toEqual({ userId: "alice" }),
    maps: (count) => expect(count).toBe(3),
  },
  "longTerm.addRelationship": {
    call: (c) =>
      c.longTerm.addRelationship(ENT1, ENT2, "VISITED", { confidence: 0.8, properties: SENT_METADATA, userId: "alice" }),
    sent: (body) =>
      expect(body).toEqual({
        sourceId: ENT1,
        targetId: ENT2,
        relationshipType: "VISITED",
        confidence: 0.8,
        properties: SENT_METADATA,
        userId: "alice",
      }),
    maps: (r) =>
      expect(r).toMatchObject({
        id: REL,
        sourceId: ENT1,
        targetId: ENT2,
        relationshipType: "VISITED",
        predicate: "visited",
        confidence: 0.8,
        created: true,
      }),
  },
  "longTerm.bulkAddEntities": {
    call: (c) =>
      c.longTerm.bulkAddEntities([
        { name: "Alice", type: "PERSON", description: "A traveller", properties: SENT_PROPERTIES, userId: "alice" },
        { name: "Alice Smith", type: "PERSON", userId: "alice" },
        { name: "Zermat", type: "LOCATION" },
        { name: "Matterhorn", type: "Peak" },
      ]),
    sent: (body) =>
      expect(body).toEqual({
        entities: [
          { name: "Alice", type: "PERSON", description: "A traveller", properties: SENT_PROPERTIES, userId: "alice" },
          { name: "Alice Smith", type: "PERSON", userId: "alice" },
          { name: "Zermat", type: "LOCATION" },
          { name: "Matterhorn", type: "Peak" },
        ],
      }),
    maps: (r) =>
      expect(r).toEqual({
        created: 1,
        merged: 1,
        reviewPending: 1,
        failed: 1,
        results: [
          { index: 0, name: "Alice", type: "PERSON", id: ENT1, resolution: "created", userId: "alice" },
          { index: 1, name: "Alice Smith", type: "PERSON", id: ENT1, resolution: "merged", mergedInto: ENT1, userId: "alice" },
          { index: 2, name: "Zermat", type: "LOCATION", id: ENT3, resolution: "review_pending", duplicateOf: ENT2 },
          {
            index: 3,
            name: "Matterhorn",
            type: "Peak",
            error: 'Type "Peak" is not declared in the active ontology (revision 2)',
          },
        ],
      }),
  },
  "longTerm.bulkAddRelationships": {
    call: (c) =>
      c.longTerm.bulkAddRelationships([
        { sourceId: ENT1, targetId: ENT2, relationshipType: "VISITED", confidence: 0.8, properties: SENT_METADATA, userId: "alice" },
        { sourceId: ENT1, targetId: ENT3, relationshipType: "admires" },
        { sourceId: ENT2, targetId: ENT4, relationshipType: "NEAR" },
      ]),
    sent: (body) =>
      expect(body).toEqual({
        relationships: [
          { sourceId: ENT1, targetId: ENT2, relationshipType: "VISITED", confidence: 0.8, properties: SENT_METADATA, userId: "alice" },
          { sourceId: ENT1, targetId: ENT3, relationshipType: "admires" },
          { sourceId: ENT2, targetId: ENT4, relationshipType: "NEAR" },
        ],
      }),
    maps: (r) =>
      expect(r).toEqual({
        created: 1,
        reasserted: 1,
        failed: 1,
        results: [
          {
            index: 0,
            id: REL,
            sourceId: ENT1,
            targetId: ENT2,
            relationshipType: "VISITED",
            predicate: "visited",
            confidence: 0.8,
            created: true,
          },
          {
            index: 1,
            id: REL2,
            sourceId: ENT1,
            targetId: ENT3,
            relationshipType: "RELATED_TO",
            predicate: "admires",
            confidence: 0.9,
            created: false,
          },
          {
            index: 2,
            sourceId: ENT2,
            targetId: ENT4,
            created: false,
            error: "source or target entity not found in this workspace",
          },
        ],
      }),
  },
  "longTerm.expandGraph": {
    call: (c) => c.longTerm.expandGraph(ENT1, [ENT3], { depth: 2, userId: "alice" }),
    sent: (body) => expect(body).toEqual({ nodeId: ENT1, loadedIds: [ENT3], depth: 2, userId: "alice" }),
    maps: (g) =>
      expect(g).toEqual({
        nodes: [
          {
            id: ENT2,
            labels: ["Entity", "LOCATION"],
            properties: { id: ENT2, name: "Zermatt", type: "LOCATION", aliases: ["Zermatt VS"], mention_count: 3 },
          },
          {
            id: MSG1,
            labels: ["Message"],
            properties: { id: MSG1, role: "user", content: "Alice is planning a trip to Zermatt." },
          },
        ],
        edges: [
          {
            id: `${ENT1}|VISITED|${ENT2}`,
            sourceId: ENT1,
            targetId: ENT2,
            type: "VISITED",
            legacyType: "",
            confidence: 0.8,
            method: "api",
            predicate: "visited",
            sourceMessageCount: 0,
          },
          {
            id: `${MSG1}|MENTIONS|${ENT1}`,
            sourceId: MSG1,
            targetId: ENT1,
            type: "MENTIONS",
            legacyType: "",
            confidence: 0.95,
            method: "llm",
            predicate: "",
            sourceMessageCount: 1,
          },
        ],
        truncated: true,
        total: 5,
        shown: 2,
      }),
  },

  // Reasoning memory
  "reasoning.startTrace": {
    call: (c) =>
      c.reasoning.startTrace(CONV, "Find a hotel in Zermatt", { metadata: SENT_METADATA, triggeredByMessageId: MSG1 }),
    sent: (body) =>
      expect(body).toEqual({
        conversationId: CONV,
        task: "Find a hotel in Zermatt",
        metadata: SENT_METADATA,
        triggeredByMessageId: MSG1,
      }),
    maps: (t) =>
      expect(t).toEqual({
        id: TRACE,
        sessionId: CONV,
        userId: "alice",
        task: "Find a hotel in Zermatt",
        steps: [],
        startedAt: T1,
        updatedAt: T1,
      }),
  },
  "reasoning.getTraceWithSteps": {
    call: (c) => c.reasoning.getTraceWithSteps(TRACE),
    maps: (t) =>
      expect(t).toEqual({
        id: TRACE,
        sessionId: CONV,
        userId: "alice",
        task: "Find a hotel in Zermatt",
        outcome: "No hotel had a free room",
        success: false,
        errorKind: "no_results",
        metrics: { latencyMs: 820.5, tokens: 1200 },
        metadata: { channel: "web" },
        startedAt: T1,
        completedAt: "2026-08-26T09:16:10Z",
        updatedAt: "2026-08-26T09:16:10Z",
        steps: [
          {
            id: STEP,
            traceId: TRACE,
            sessionId: CONV,
            stepNumber: 1,
            thought: "Look up hotels",
            action: "search_hotels",
            observation: "No hotel has a free room",
            metadata: { model: "gpt-4o" },
            createdAt: T1,
            toolCalls: [
              {
                id: TOOL,
                toolName: "search_hotels",
                arguments: {},
                input: '{"city":"Zermatt"}',
                status: "timeout",
                durationMs: 5000,
                error: "upstream timed out",
                createdAt: "2026-08-26T09:15:31Z",
              },
              {
                id: TOOL2,
                toolName: "search_hotels",
                arguments: {},
                input: '{"city":"Zermatt"}',
                output: '{"hotels":[]}',
                status: "success",
                durationMs: 120,
                createdAt: "2026-08-26T09:15:37Z",
              },
            ],
          },
        ],
      }),
  },
  "reasoning.completeTrace": {
    call: (c) =>
      c.reasoning.completeTrace(TRACE, {
        outcome: "Booked the Hotel Matterhorn",
        success: true,
        errorKind: "none",
        metrics: SENT_METRICS,
        relatedEntityIds: [ENT2],
      }),
    sent: (body) =>
      expect(body).toEqual({
        outcome: "Booked the Hotel Matterhorn",
        success: true,
        errorKind: "none",
        metrics: SENT_METRICS,
        relatedEntityIds: [ENT2],
      }),
    maps: (t) =>
      expect(t).toEqual({
        id: TRACE,
        sessionId: CONV,
        task: "Find a hotel in Zermatt",
        steps: [],
        outcome: "Booked the Hotel Matterhorn",
        success: true,
        startedAt: T1,
        completedAt: T2,
        userId: "alice",
        updatedAt: T2,
      }),
  },
  "reasoning.listTraces": {
    call: (c) => c.reasoning.listTraces({ sessionId: CONV, limit: 1, offset: 2, userId: "alice" }),
    query: (q) => expect(q).toEqual({ conversationId: CONV, limit: "1", offset: "2", userId: "alice" }),
    maps: (page) =>
      expect(page).toEqual({
        traces: [
          {
            id: TRACE,
            sessionId: CONV,
            userId: "alice",
            task: "Find a hotel in Zermatt",
            outcome: "No hotel had a free room",
            success: false,
            errorKind: "no_results",
            metrics: { latencyMs: 820.5, tokens: 1200 },
            metadata: { channel: "web" },
            startedAt: T1,
            completedAt: "2026-08-26T09:16:10Z",
            updatedAt: "2026-08-26T09:16:10Z",
            steps: [
              {
                id: STEP,
                traceId: TRACE,
                sessionId: CONV,
                stepNumber: 1,
                thought: "Look up hotels",
                action: "search_hotels",
                observation: "No hotel has a free room",
                metadata: { model: "gpt-4o" },
                createdAt: T1,
                toolCalls: [
                  {
                    id: TOOL,
                    toolName: "search_hotels",
                    arguments: {},
                    input: '{"city":"Zermatt"}',
                    status: "timeout",
                    durationMs: 5000,
                    error: "upstream timed out",
                    createdAt: "2026-08-26T09:15:31Z",
                  },
                  {
                    id: TOOL2,
                    toolName: "search_hotels",
                    arguments: {},
                    input: '{"city":"Zermatt"}',
                    status: "success",
                    durationMs: 120,
                    createdAt: "2026-08-26T09:15:37Z",
                  },
                ],
              },
            ],
          },
        ],
        hasMore: true,
      }),
  },
  "reasoning.recordStep": {
    call: (c) =>
      c.reasoning.recordStep({
        conversationId: CONV,
        traceId: TRACE,
        reasoning: "Look up hotels",
        actionTaken: "search_hotels",
        result: "Found 3 hotels",
        metadata: SENT_METADATA,
      }),
    sent: (body) =>
      expect(body).toEqual({
        conversationId: CONV,
        traceId: TRACE,
        reasoning: "Look up hotels",
        actionTaken: "search_hotels",
        result: "Found 3 hotels",
        metadata: SENT_METADATA,
      }),
    maps: (s) =>
      expect(s).toEqual({
        id: STEP,
        conversationId: CONV,
        traceId: TRACE,
        stepNumber: 1,
        reasoning: "Look up hotels",
        actionTaken: "search_hotels",
        result: "Found 3 hotels",
        createdAt: "",
      }),
  },
  "reasoning.recordToolCall": {
    call: (c) =>
      c.reasoning.recordToolCall(STEP, "search_hotels", { city: "Zermatt" }, {
        result: '{"count":3}',
        durationMs: 120,
        messageId: MSG1,
        touchedEntityIds: [ENT2],
      }),
    sent: (body) =>
      expect(body).toEqual({
        stepId: STEP,
        toolName: "search_hotels",
        input: '{"city":"Zermatt"}',
        output: '{"count":3}',
        status: "success",
        durationMs: 120,
        messageId: MSG1,
        touchedEntityIds: [ENT2],
      }),
    maps: (t) => expect(t).toMatchObject({ id: TOOL, toolName: "search_hotels", status: "success" }),
  },
  "reasoning.getToolStats": {
    call: (c) => c.reasoning.getToolStats("search_hotels"),
    query: (q) => expect(q).toEqual({ toolName: "search_hotels" }),
    maps: (list) =>
      expect(list).toEqual([
        {
          name: "search_hotels",
          totalCalls: 3,
          successfulCalls: 2,
          failedCalls: 1,
          successRate: 0.6667,
          avgDurationMs: 120.5,
          lastUsedAt: T1,
        },
      ]),
  },
  "reasoning.getSimilarTraces": {
    call: (c) =>
      c.reasoning.getSimilarTraces("Find a hotel in Zermatt", {
        limit: 3,
        successOnly: false,
        minScore: 0.5,
        sessionId: CONV,
        userId: "alice",
      }),
    sent: (body) =>
      expect(body).toEqual({
        query: "Find a hotel in Zermatt",
        limit: 3,
        successOnly: false,
        minScore: 0.5,
        conversationId: CONV,
        userId: "alice",
      }),
    maps: (traces) =>
      expect(traces).toEqual([
        {
          id: TRACE,
          sessionId: CONV,
          userId: "alice",
          task: "Find a hotel in Zermatt",
          outcome: "Booked the Hotel Matterhorn",
          success: true,
          score: 0.92,
          startedAt: T1,
          completedAt: "2026-08-26T09:20:00Z",
          updatedAt: "2026-08-26T09:20:00Z",
          steps: [
            {
              id: STEP,
              traceId: TRACE,
              sessionId: CONV,
              stepNumber: 1,
              thought: "Look up hotels",
              action: "search_hotels",
              observation: "Found 3 hotels",
              createdAt: T1,
              toolCalls: [
                {
                  id: TOOL,
                  toolName: "search_hotels",
                  arguments: {},
                  input: '{"city":"Zermatt"}',
                  status: "success",
                  durationMs: 120,
                  createdAt: T1,
                },
              ],
            },
          ],
        },
      ]),
  },
  "reasoning.searchSteps": {
    call: (c) =>
      c.reasoning.searchSteps("hotels in Zermatt", { limit: 5, successOnly: true, minScore: 0.5, userId: "alice" }),
    sent: (body) =>
      expect(body).toEqual({ query: "hotels in Zermatt", limit: 5, successOnly: true, minScore: 0.5, userId: "alice" }),
    maps: (matches) =>
      expect(matches).toEqual([
        {
          step: {
            id: STEP,
            traceId: TRACE,
            sessionId: CONV,
            stepNumber: 1,
            thought: "Look up hotels",
            action: "search_hotels",
            observation: "Found 3 hotels",
            metadata: { model: "gpt-4o" },
            createdAt: T1,
            toolCalls: [
              {
                id: TOOL,
                toolName: "search_hotels",
                arguments: {},
                input: '{"city":"Zermatt"}',
                status: "success",
                durationMs: 120,
                createdAt: T1,
              },
            ],
          },
          score: 0.88,
          task: "Find a hotel in Zermatt",
          outcome: "Booked the Hotel Matterhorn",
          success: true,
        },
      ]),
  },
  "reasoning.linkTraceToMessage": {
    call: (c) => c.reasoning.linkTraceToMessage(TRACE, MSG1),
    sent: (body) => expect(body).toEqual({ messageId: MSG1 }),
    maps: (result) => expect(result).toBeUndefined(),
  },
  "reasoning.listSteps": {
    call: (c) => c.reasoning.listSteps(CONV),
    maps: (list) =>
      expect(list[0]).toMatchObject({ id: STEP, traceId: TRACE, stepNumber: 1, reasoning: "Look up hotels", actionTaken: "search_hotels" }),
  },
  "reasoning.explainStep": {
    call: (c) => c.reasoning.explainStep(STEP),
    maps: (s) => {
      expect(s).toMatchObject({ id: STEP, conversationId: CONV, actionTaken: "search_hotels" });
      expect(s.toolCalls[0]).toEqual({
        id: TOOL,
        toolName: "search_hotels",
        arguments: {},
        input: '{"city":"Zermatt"}',
        output: '{"count":3}',
        status: "success",
        durationMs: 120,
        createdAt: T1,
      });
      expect(s.influencedEntities[0]).toMatchObject({ id: ENT2, name: "Zermatt" });
    },
  },
  "reasoning.getTraceByConversation": {
    call: (c) => c.reasoning.getTraceByConversation(CONV),
    maps: (t) => {
      expect(t.conversationId).toBe(CONV);
      expect(t.steps[0]).toMatchObject({ id: STEP, traceId: TRACE, stepNumber: 1, reasoning: "Look up hotels" });
      expect(t.toolCalls[0]).toMatchObject({ id: TOOL, toolName: "search_hotels" });
    },
  },
  "reasoning.getEntityProvenance": {
    call: (c) => c.reasoning.getEntityProvenance(ENT2),
    maps: (p) => {
      expect(p.entityId).toBe(ENT2);
      expect(p.steps[0]).toMatchObject({ id: STEP, conversationId: CONV });
    },
  },

  // Query console
  "query.cypher": {
    call: (c) =>
      c.query.cypher({
        cypher: "MATCH (e:Entity {userId: $user_id}) RETURN e.name AS entityName ORDER BY entityName",
        params: { user_id: "alice" },
        offset: 1000,
      }),
    sent: (body) => {
      expect(body.params).toEqual({ user_id: "alice" });
      expect(body.offset).toBe(1000);
    },
    maps: (r) => {
      expect(r.columns).toEqual(["entityName"]);
      expect(r.rows[0]).toEqual({ entityName: "Alice" });
      expect(r).toMatchObject({ offset: 1000, hasMore: true, nextOffset: 1001 });
    },
  },

  // Auth
  "auth.listApiKeys": {
    call: (c) => c.auth.listApiKeys(),
    maps: (keys) =>
      expect(keys[0]).toMatchObject({
        id: KEY,
        label: "ci",
        workspaceId: WS,
        scopes: ["memory:read", "memory:write"],
        createdAt: T1,
        expiresAt: "2026-11-24T09:15:30Z",
      }),
  },
  "auth.createApiKey": {
    call: (c) =>
      c.auth.createApiKey({
        label: "ci",
        category: "workspace",
        workspaceId: WS,
        allowProvision: true,
        expiresInMinutes: 60,
      }),
    sent: (body) =>
      expect(body).toEqual({
        label: "ci",
        category: "workspace",
        workspaceId: WS,
        allowProvision: true,
        expiresInMinutes: 60,
      }),
    maps: (k) =>
      expect(k).toMatchObject({
        id: KEY,
        key: "nams_contract-created",
        label: "ci",
        category: "workspace",
        workspaceId: WS,
        expiresAt: "2026-08-26T10:15:30Z",
      }),
  },
  "auth.revokeApiKey": {
    call: (c) => c.auth.revokeApiKey(KEY),
  },
  "auth.rotateApiKey": {
    call: (c) => c.auth.rotateApiKey(KEY),
    maps: (k) =>
      expect(k).toMatchObject({
        id: KEY,
        key: "nams_contract-rotated",
        label: "ci",
        expiresAt: "2026-08-26T10:45:30Z",
      }),
  },
  "auth.revealApiKey": {
    call: (c) => c.auth.revealApiKey(KEY),
    maps: (k) => expect(k).toMatchObject({ id: KEY, key: "nams_contract-revealed" }),
  },
  "auth.refreshAccessToken": {
    call: (c) => c.auth.refreshAccessToken("contract-refresh"),
    maps: (t) => expect(t).toEqual({ accessToken: "contract-access-token", refreshToken: "contract-refresh-token" }),
    sent: (body) => expect(body).toEqual({ refresh_token: "contract-refresh" }),
  },

  // Ontologies
  "ontology.list": {
    call: (c) => c.ontology.list(),
    maps: (list) =>
      expect(list).toEqual([
        {
          id: ONT,
          name: "travel",
          displayName: "Travel",
          description: "Trips and places",
          emoji: "plane",
          tagline: "Go places",
          isActive: true,
          isSystem: false,
          currentRevision: 2,
        },
      ]),
  },
  "ontology.get": {
    call: (c) => c.ontology.get(ONT),
    maps: (o) =>
      expect(o).toEqual({
        record: {
          id: ONT,
          name: "travel",
          description: "Trips and places",
          isSystem: false,
          workspaceId: WS,
          sourceSha: "9c1d2e3",
          createdBy: "alice",
          createdAt: T1,
        },
        versions: [VERSION],
      }),
  },
  "ontology.getVersion": {
    call: (c) => c.ontology.getVersion(ONT, 2),
    maps: (v) => {
      expect(v).toEqual(VERSION);
      expect(Object.keys(v)).not.toContain("semverTag");
    },
  },
  "ontology.getActive": {
    call: (c) => c.ontology.getActive(),
    maps: (a) =>
      expect(a).toEqual({
        document: TRAVEL,
        ontologyId: ONT,
        versionId: VER,
        revision: 2,
        validationMode: "strict",
        schemaHash: "sha256:1f2e",
      }),
  },
  "ontology.cloneTemplate": {
    call: (c) => c.ontology.cloneTemplate("travel"),
    maps: (v) => expect(v).toEqual({ ...VERSION, revision: 1 }),
  },
  "ontology.create": {
    call: (c) => c.ontology.create({ schema: TRAVEL, validationMode: "strict", message: "Add Guest" }),
    sent: (body) => expect(body).toEqual({ ontology: TRAVEL_WIRE, validation_mode: "strict", message: "Add Guest" }),
    maps: (v) => expect(v).toEqual(VERSION),
  },
  "ontology.update": {
    call: (c) => c.ontology.update({ id: ONT, schema: TRAVEL, validationMode: "strict", message: "Add Guest" }),
    sent: (body) => expect(body).toEqual({ ontology: TRAVEL_WIRE, validation_mode: "strict", message: "Add Guest" }),
    maps: (v) => expect(v).toEqual(VERSION),
  },
  "ontology.activate": {
    call: (c) => c.ontology.activate(VER),
    sent: (body) => expect(body).toEqual({ version_id: VER }),
    maps: (v) => expect(v).toEqual(VERSION),
  },
  "ontology.delete": {
    call: (c) => c.ontology.delete(ONT),
  },
  "ontology.importDocument": {
    call: (c) => c.ontology.importDocument({ format: "arrows", content: '{"nodes":[{"id":"n0","labels":["Hotel"]}]}' }),
    sent: (body) => expect(body).toEqual({ format: "arrows", content: '{"nodes":[{"id":"n0","labels":["Hotel"]}]}' }),
    maps: (r) =>
      expect(r).toEqual({
        document: TRAVEL,
        warnings: [{ code: "unknown_field", message: "Ignored field colour", path: "entity_types[0].colour" }],
        detectedFormat: "arrows",
        suggestedName: "travel",
      }),
  },
  "ontology.diff": {
    call: (c) => c.ontology.diff(ONT, 1, 2),
    query: (q) => expect(q).toEqual({ from: "1", to: "2" }),
    maps: (d) =>
      expect(d).toEqual({
        fromRevision: 1,
        toRevision: 2,
        entityTypes: {
          added: [TRAVEL.entityTypes[1]],
          removed: [{ label: "Lodging", poleType: "LOCATION", properties: [] }],
          modified: [{ label: "Hotel", fields: ["description", "properties"] }],
          renamed: [{ from: "Inn", to: "Hotel" }],
        },
        relationships: {
          added: [TRAVEL.relationships[0]],
          removed: [{ type: "LOCATED_IN", source: "Hotel", target: "City" }],
        },
        modeChange: { from: "permissive", to: "strict" },
      }),
  },
  "ontology.migrate": {
    call: (c) => c.ontology.migrate(ONT, MIGRATION_SPEC),
    sent: (body) =>
      expect(body).toEqual({
        spec: {
          from_version_id: VER0,
          to_version_id: VER,
          type_mappings: [{ from: "Lodging", to: "Hotel", match_by: "property", to_pole: "Location" }],
          batch_size: 500,
          dry_run: true,
          dedup_by_name: true,
        },
      }),
    maps: (j) =>
      expect(j).toEqual({
        id: JOB,
        ontologyId: ONT,
        workspaceId: WS,
        spec: MIGRATION_SPEC,
        status: "pending",
        total: 10,
        processed: 0,
        errored: 0,
        createdBy: "alice",
        createdAt: T1,
        updatedAt: "2026-08-26T09:16:00Z",
      }),
  },
  "ontology.listPendingTypes (GET /v1/ontologies/pending-types)": {
    call: (c) => c.ontology.listPendingTypes(),
    maps: (list) => expect(list).toEqual([LODGE, CONCIERGE]),
  },
  "ontology.listPendingTypes (GET /v1/ontologies/{id}/pending-types)": {
    call: (c) => c.ontology.listPendingTypes({ ontologyId: ONT }),
    path: `/v1/ontologies/${ONT}/pending-types`,
    maps: (list) => expect(list).toEqual([LODGE, HOSTEL, CONCIERGE, PORTER]),
  },
  "ontology.mapPendingType": {
    call: (c) => c.ontology.mapPendingType(ONT, LODGE.id, "Hotel"),
    path: `/v1/ontologies/${ONT}/pending-types/${LODGE.id}/map`,
    sent: (body) => expect(body).toEqual({ target: "Hotel" }),
    maps: (v) =>
      expect(v).toEqual({
        ...VERSION,
        id: VER3,
        revision: 3,
        message: 'Mapped "Lodge" -> Hotel',
        schemaHash: "sha256:7a9c",
        createdAt: T2,
        document: { ...TRAVEL, extractionAliases: { ...TRAVEL.extractionAliases, Lodge: "Hotel" } },
      }),
  },
  "ontology.getMigration": {
    call: (c) => c.ontology.getMigration(JOB),
    maps: (j) =>
      expect(j).toEqual({
        id: JOB,
        ontologyId: ONT,
        workspaceId: WS,
        spec: MIGRATION_SPEC,
        status: "failed",
        total: 10,
        processed: 10,
        errored: 1,
        errorMessage: "batch 2: constraint violation",
        createdBy: "alice",
        createdAt: T1,
        updatedAt: "2026-08-26T09:16:00Z",
        startedAt: "2026-08-26T09:15:31Z",
        completedAt: "2026-08-26T09:16:00Z",
      }),
  },

  // Skills: NAMS names each field as the SDK does, and a null is left out.
  "skills.getCapabilities": {
    call: (c) => c.skills.getCapabilities(),
    maps: (r) => expect(r).toEqual(skillsFixture("GET /v1/skills/capabilities")),
  },
  "skills.generate": {
    call: (c) =>
      c.skills.generate(
        { type: "traces", traceIds: [TRACE], userId: "alice", focusEntityIds: [ENT1] },
        { nameHint: "book-a-hotel", skillId: SKILL, procedureFormat: "graph" },
      ),
    sent: (body) =>
      expect(body).toEqual({
        scope: { type: "traces", traceIds: [TRACE], userId: "alice", focusEntityIds: [ENT1] },
        nameHint: "book-a-hotel",
        skillId: SKILL,
        procedureFormat: "graph",
      }),
    maps: (r) => expect(r).toEqual({ runId: RUN, status: "extracting", deduplicated: true }),
  },
  "skills.getRun": {
    call: (c) => c.skills.getRun(RUN),
    maps: (r) => {
      expect(r).toEqual(skillsFixture("GET /v1/skills/runs/{id}"));
      expect(r).not.toHaveProperty("skillVersionId");
    },
  },
  "skills.list": {
    call: (c) => c.skills.list(),
    maps: (r) => {
      expect(r).toEqual((skillsFixture("GET /v1/skills") as { skills: unknown[] }).skills);
      expect(r[1]).toEqual({
        id: `sk-run-${id(82)}`,
        name: "compare-hotel-prices",
        description: "Compare the prices of hotels in a city.",
        status: "draft",
        latestVersionId: `sv-run-${id(82)}`,
        updatedAt: "2026-08-26T09:40:00Z",
        latestVersion: "0.1.0",
        groundingScore: 0.62,
        reviewStatus: "rejected",
        attested: false,
        driftStatus: "unknown",
      });
      expect(r[2]).toStrictEqual({
        id: `sk-run-${id(83)}`,
        name: "cancel-a-booking",
        description: "Cancel a hotel booking and confirm the refund.",
        status: "in_review",
        latestVersionId: `sv-run-${id(83)}`,
        updatedAt: "2026-08-26T09:40:00Z",
        attested: false,
        driftStatus: "unknown",
      });
    },
  },
  "skills.get": {
    call: (c) => c.skills.get(SKILL),
    maps: (r) => {
      expect(r).toEqual(skillsFixture("GET /v1/skills/{id}"));
      expect(r.versions[0]).not.toHaveProperty("publishedAt");
    },
  },
  "skills.review": {
    call: (c) => c.skills.review(SKILL, "approve", { feedback: "Clear and grounded." }),
    sent: (body) => expect(body).toEqual({ decision: "approve", feedback: "Clear and grounded." }),
    maps: (r) => expect(r).toEqual({ reviewStatus: "approved", skillId: SKILL }),
  },
  "skills.publish": {
    call: (c) => c.skills.publish(SKILL),
    maps: (r) => expect(r).toEqual({ status: "published", skillId: SKILL, attested: true }),
  },
  "skills.delete": {
    call: (c) => c.skills.delete(SKILL),
    maps: (r) => expect(r).toEqual({ status: "deleted", skillId: SKILL }),
  },
  "skills.listPublished": {
    call: (c) => c.skills.listPublished(),
    maps: (r) => {
      const { $schema, ...rest } = skillsFixture("GET /v1/skills/published") as Record<string, unknown>;
      expect(r).toEqual({ schema: $schema, ...rest });
    },
  },
  "skills.verify": {
    call: (c) => c.skills.verify(SKILL, { version: SKILL_VERSION }),
    query: (q) => expect(q).toEqual({ version: SKILL_VERSION }),
    maps: (r) => expect(r).toEqual(skillsFixture("GET /v1/skills/{id}/verify")),
  },
  "skills.explainProvenance": {
    call: (c) => c.skills.explainProvenance(SKILL, { version: SKILL_VERSION }),
    query: (q) => expect(q).toEqual({ version: SKILL_VERSION }),
    maps: (r) => expect(r).toEqual(skillsFixture("GET /v1/skills/{id}/explain-provenance")),
  },
  "skills.getDrift": {
    call: (c) => c.skills.getDrift(SKILL, { version: SKILL_VERSION }),
    query: (q) => expect(q).toEqual({ version: SKILL_VERSION }),
    maps: (r) => expect(r).toEqual(skillsFixture("GET /v1/skills/{id}/drift")),
  },
  "skills.getGovernance": {
    call: (c) => c.skills.getGovernance(),
    maps: (r) => expect(r).toEqual(skillsFixture("GET /v1/skills/governance")),
  },
  "skills.previewEdit": {
    call: (c) =>
      c.skills.previewEdit(
        SKILL,
        [
          { op: "edit_criterion", stepId: "step-001", criterion: "At least three hotels are found." },
          { op: "reorder", stepId: "step-002", position: 2 },
          { op: "retype", stepId: "step-002", kind: "description" },
          { op: "remove", stepId: "step-003" },
        ],
        { version: SKILL_VERSION },
      ),
    sent: (body) =>
      expect(body).toEqual({
        ops: [
          { op: "edit_criterion", stepId: "step-001", criterion: "At least three hotels are found." },
          { op: "reorder", stepId: "step-002", position: 2 },
          { op: "retype", stepId: "step-002", kind: "description" },
          { op: "remove", stepId: "step-003" },
        ],
        version: SKILL_VERSION,
      }),
    maps: (r) => {
      expect(r).toEqual(skillsFixture("POST /v1/skills/{id}/edit"));
      expect(r).not.toHaveProperty("errors");
      expect(r.steps[0]).not.toHaveProperty("dependsOn");
    },
  },
  "skills.commitEdit": {
    call: (c) => c.skills.commitEdit(SKILL, [{ op: "remove", stepId: "step-003" }]),
    sent: (body) => expect(body).toEqual({ ops: [{ op: "remove", stepId: "step-003" }] }),
    maps: (r) => expect(r).toEqual({ runId: `run-${id(84)}`, status: "queued" }),
  },
  "skills.extractSubprocedure": {
    call: (c) => c.skills.extractSubprocedure(SKILL, ["step-001", "step-002"], { name: "search-and-book" }),
    sent: (body) => expect(body).toEqual({ stepIds: ["step-001", "step-002"], name: "search-and-book" }),
    maps: (r) => expect(r).toEqual({ runId: `run-${id(85)}`, status: "queued", composeStepIds: ["step-001", "step-002"] }),
  },
  "skills.download": {
    call: (c) => c.skills.download(SKILL, { version: SKILL_VERSION }),
    query: (q) => expect(q).toEqual({ version: SKILL_VERSION }),
    // The fixture has no body: the zip's bytes are checked in the REST transport tests.
    maps: (bytes) => expect(bytes).toEqual(new Uint8Array()),
  },

  // Workspace
  "workspace.create": {
    call: (c) => c.workspace.create("travel-agents", { deleteAfterMinutes: 60 }),
    sent: (body) => expect(body).toEqual({ name: "travel-agents", deleteAfterMinutes: 60 }),
    maps: (w) =>
      expect(w).toEqual({ id: WS2, name: "travel-agents", status: "pending", deleteAt: "2026-08-26T10:15:30Z" }),
  },
  "workspace.list": {
    call: (c) => c.workspace.list(),
    maps: (list) =>
      expect(list).toEqual([
        { id: WS, name: "default", status: "active", role: "owner", dbMode: "managed" },
        { id: WS2, name: "travel-agents", dbMode: "external" },
      ]),
  },
  "workspace.get": {
    call: (c) => c.workspace.get(),
    maps: (w) =>
      expect(w).toEqual({
        id: WS,
        name: "default",
        status: "error",
        statusMessage: "The database did not answer.",
        dbMode: "managed",
        createdAt: T1,
        deleteAt: "2026-08-26T10:15:30Z",
        managedDbInactivityDays: 30,
      }),
  },
  "workspace.rename": {
    call: (c) => c.workspace.rename("travel"),
    sent: (body) => expect(body).toEqual({ name: "travel" }),
    maps: (r) => expect(r).toBeUndefined(),
  },
  "workspace.delete": {
    call: (c) => c.workspace.delete(),
    maps: (r) => expect(r).toBeUndefined(),
  },
  "workspace.provision": {
    call: (c) => c.workspace.provision({ restoreFromArchive: "Jm9xk2Lr0a8Q" }),
    sent: (body) => expect(body).toEqual({ restoreFromArchive: "Jm9xk2Lr0a8Q" }),
    maps: (r) => expect(r).toEqual({ status: "restoring", adopted: false }),
  },
  "workspace.reprovision": {
    call: (c) => c.workspace.reprovision({ restoreFromArchive: "Jm9xk2Lr0a8Q" }),
    sent: (body) => expect(body).toEqual({ restoreFromArchive: "Jm9xk2Lr0a8Q" }),
    maps: (r) =>
      expect(r).toEqual({
        status: "provisioning",
        retry: true,
        message: "The database is still starting. Call again to continue.",
      }),
  },
  "workspace.listArchives": {
    call: (c) => c.workspace.listArchives(),
    maps: (list) =>
      expect(list).toEqual([
        { id: "Jm9xk2Lr0a8Q", createdAt: "2026-10-01T03:00:00Z", expiresAt: "2026-10-31T03:00:00Z", nodes: 1520, relationships: 3410 },
      ]),
  },
  "workspace.listMembers": {
    call: (c) => c.workspace.listMembers(),
    maps: (list) =>
      expect(list).toEqual([
        { id: ALICE, email: "alice@example.com", name: "Alice", role: "owner", joinedAt: T1 },
        { id: IVY, role: "developer", joinedAt: T2 },
        { id: "auth0|65f1c2d4e5f6a7b8c9d0e1f3", email: "grace@example.com", name: "Grace" },
      ]),
  },
  "workspace.inviteMember": {
    call: (c) => c.workspace.inviteMember({ email: "ivy@example.com", role: "developer" }),
    sent: (body) => expect(body).toEqual({ email: "ivy@example.com", role: "developer" }),
    maps: (r) =>
      expect(r).toEqual({
        status: "invited",
        invitation: {
          id: INV,
          workspaceId: WS,
          workspaceName: "default",
          email: "ivy@example.com",
          role: "developer",
          status: "pending",
          invitedBy: ALICE,
          invitedByName: "Alice",
          createdAt: "2026-10-16T12:00:00Z",
          expiresAt: "2026-10-23T12:00:00Z",
        },
        inviteToken: "inv_3f9a6c0d2b7e4f18a5c1",
        inviteUrl: "https://memory.neo4jlabs.com/invite/inv_3f9a6c0d2b7e4f18a5c1",
      }),
  },
  "workspace.removeMember": {
    call: (c) => c.workspace.removeMember(IVY),
    maps: (r) => expect(r).toBeUndefined(),
  },
  "workspace.listInvitations": {
    call: (c) => c.workspace.listInvitations(),
    maps: (list) => {
      expect(list.map((i: { id: string }) => i.id)).toEqual([INV, INV2]);
      expect(list[1]).toMatchObject({ inviteeUserId: IVY, role: "viewer", status: "expired" });
      expect(list[1].email).toBeUndefined();
    },
  },
  "workspace.revokeInvitation": {
    call: (c) => c.workspace.revokeInvitation(INV),
    maps: (r) => expect(r).toBeUndefined(),
  },
  "workspace.listMyInvitations": {
    call: (c) => c.workspace.listMyInvitations(),
    maps: (list) =>
      expect(list[0]).toMatchObject({ id: INV, workspaceId: WS2, workspaceName: "travel-agents", status: "pending" }),
  },
  "workspace.acceptInvitation": {
    call: (c) => c.workspace.acceptInvitation(INV),
    maps: (i) => expect(i).toMatchObject({ id: INV, workspaceId: WS2, status: "accepted", role: "developer" }),
  },
  "workspace.declineInvitation": {
    call: (c) => c.workspace.declineInvitation(INV),
    maps: (r) => expect(r).toBeUndefined(),
  },
  "workspace.leave": {
    call: (c) => c.workspace.leave(WS2),
    maps: (r) => expect(r).toBeUndefined(),
  },
  "workspace.getDatabase": {
    call: (c) => c.workspace.getDatabase(),
    maps: (d) =>
      expect(d).toEqual({
        mode: "managed",
        connections: {
          rw: { uri: "neo4j+s://abc123.databases.neo4j.io", database: "neo4j", username: "ws_rw" },
        },
      }),
  },
  "workspace.switchDatabase": {
    call: (c) =>
      c.workspace.switchDatabase("external", {
        uri: "neo4j+s://db.example.com",
        username: "nams",
        password: "external-password",
        database: "memory",
      }),
    sent: (body) =>
      expect(body).toEqual({
        mode: "external",
        connection: { uri: "neo4j+s://db.example.com", username: "nams", password: "external-password", database: "memory" },
      }),
    maps: (r) => expect(r).toEqual({ mode: "managed", status: "active", reused: true }),
  },
  "workspace.testDatabaseConnection": {
    call: (c) =>
      c.workspace.testDatabaseConnection({ uri: "neo4j+s://db.example.com", username: "nams", password: "external-password" }),
    sent: (body) => expect(body).toEqual({ uri: "neo4j+s://db.example.com", username: "nams", password: "external-password" }),
    maps: (r) => expect(r).toEqual({ success: false, error: "connection failed" }),
  },
  "workspace.revealDatabaseCredentials": {
    call: (c) => c.workspace.revealDatabaseCredentials(),
    maps: (d) =>
      expect(d).toEqual({
        mode: "external",
        connection: { uri: "neo4j+s://db.example.com", database: "memory", username: "nams", password: "fixture-password" },
      }),
  },
  "workspace.getResolutionConfig": {
    call: (c) => c.workspace.getResolutionConfig(),
    maps: (r) => expect(r).toEqual({ ...RESOLUTION, reviewThreshold: 0.78, corefMerge: true, vectorOverfetch: 4 }),
  },
  "workspace.setResolutionConfig": {
    call: (c) => c.workspace.setResolutionConfig({ reviewThreshold: 0.8, topK: 25, corefMerge: false, vectorOverfetch: 6 }),
    sent: (body) => expect(body).toEqual({ review_threshold: 0.8, top_k: 25, coref_merge: false, vector_overfetch: 6 }),
    maps: (r) => expect(r).toEqual({ ...RESOLUTION, reviewThreshold: 0.8, corefMerge: false, vectorOverfetch: 6 }),
  },
  "workspace.getRelationsConfig": {
    call: (c) => c.workspace.getRelationsConfig(),
    maps: (r) =>
      expect(r).toEqual({
        enabled: true,
        allowedTypes: ["WORKS_AT", "LOCATED_IN"],
        fallbackType: "RELATED_TO",
        minConfidence: 0.5,
        customDescriptions: RELATION_DESCRIPTIONS,
        ontologyTypes: ["STAYS_AT"],
        effectiveAllowedTypes: ["WORKS_AT", "LOCATED_IN", "STAYS_AT"],
      }),
  },
  "workspace.setRelationsConfig": {
    call: (c) =>
      c.workspace.setRelationsConfig({
        allowedTypes: ["WORKS_AT"],
        customDescriptions: RELATION_DESCRIPTIONS,
        ontologyTypes: ["STAYS_AT"],
        effectiveAllowedTypes: ["WORKS_AT", "STAYS_AT"],
      }),
    sent: (body) => expect(body).toEqual({ allowed_types: ["WORKS_AT"], custom_descriptions: RELATION_DESCRIPTIONS }),
    maps: (r) => expect(r).toMatchObject({ allowedTypes: ["WORKS_AT"], effectiveAllowedTypes: ["WORKS_AT", "STAYS_AT"] }),
  },
  "reviews.list": {
    call: (c) => c.reviews.list({ status: "pending", band: "similarity", limit: 2, offset: 4 }),
    query: (q) => expect(q).toEqual({ status: "pending", band: "similarity", limit: "2", offset: "4" }),
    maps: (page) => {
      expect(page.pairs).toHaveLength(2);
      expect(page.pairs[0]).toEqual({
        pairId: PAIR,
        sourceId: ENT4,
        sourceName: "Alice Smith",
        sourceType: "PERSON",
        targetId: ENT1,
        targetName: "Alice",
        targetType: "PERSON",
        confidence: 0.86,
        method: "fuzzy",
        evidence: "Same first name, same trip",
        createdAt: T1,
        status: "pending",
        relatedPairs: 1,
        mergeRelCount: 2,
      });
      expect(page.truncated).toBe(true);
    },
  },
  "reviews.getStats": {
    call: (c) => c.reviews.getStats(),
    maps: (s) => {
      expect(s.counts).toEqual({ pending: 2, confirmed: 3, rejected: 1, skipped: 1, pendingTypeConflict: 1, pendingSimilarity: 1 });
      expect(s.topTypeConflicts).toEqual([{ sourceType: "PERSON", targetType: "ORGANIZATION", count: 1 }]);
      expect(s.confidenceDistribution).toHaveLength(7);
      expect(s.confidenceDistribution[0]).toEqual({ threshold: 0.99, atOrAbove: 1 });
    },
  },
  "reviews.decide": {
    call: (c) => c.reviews.decide(ENT4, ENT1, "confirm", { resolvedType: "PERSON" }),
    path: `/v1/reviews/${PAIR}/decision`,
    sent: (body) => expect(body).toEqual({ sourceId: ENT4, targetId: ENT1, action: "confirm", resolvedType: "PERSON" }),
    maps: (d) =>
      expect(d).toEqual({ status: "confirmed", sourceId: ENT4, targetId: ENT1, mergedInto: ENT1, resolvedType: "PERSON", reviewedBy: ALICE }),
  },
  "reviews.reopen": {
    call: (c) => c.reviews.reopen(ENT4, ENT1),
    path: `/v1/reviews/${PAIR}/reopen`,
    sent: (body) => expect(body).toEqual({ sourceId: ENT4, targetId: ENT1 }),
    maps: (r) => expect(r).toEqual({ status: "pending", sourceId: ENT4, targetId: ENT1, reversedMerge: true }),
  },
};

/** The fixture's body without its nulls, which the Skills methods leave out. */
function skillsFixture(operation: string): unknown {
  return withoutNulls(fixture(operation).body);
}

function withoutNulls(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(withoutNulls);
  if (value === null || typeof value !== "object") return value;
  return Object.fromEntries(
    Object.entries(value)
      .filter(([, v]) => v !== null)
      .map(([k, v]) => [k, withoutNulls(v)]),
  );
}

const mapped = coverage("typescript");
let contract: Contract;
let stub: Stub;

beforeAll(async () => {
  contract = await Contract.load();
  stub = await Stub.start(contract);
});

afterAll(async () => {
  await stub.stop();
});

async function check(method: string, c: Case): Promise<void> {
  const operation = mapped.get(method);
  expect(operation, `coverage.json maps no operation to ${method}`).toBeDefined();
  stub.reset();
  const client = new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });
  const result = await c.call(client);

  const [first] = stub.requests as [CapturedRequest];
  expect(first, `${method} sent no request`).toBeDefined();
  expect(contract.operationOf(first)).toBe(operation);
  for (const request of stub.requests) {
    expect(contract.validateRequest(request), `${request.method} ${request.path}`).toEqual([]);
  }
  c.sent?.(first.body);
  c.query?.(first.query);
  if (c.path) expect(first.path).toBe(c.path);

  const reply = fixture(operation!);
  expect(contract.validateResponse(operation!, reply.status, reply.body)).toEqual([]);
  c.maps?.(result);
}

describe("REST contract", () => {
  it("has one contract test for each method that coverage.json maps for TypeScript", () => {
    expect(Object.keys(cases).sort()).toEqual([...mapped.keys()].sort());
  });

  it("has no ontology method that coverage.json does not map for TypeScript", () => {
    const { ontology } = new MemoryClient({ endpoint: "http://nams.test/v1", transport: "rest" });
    const methods = Object.getOwnPropertyNames(Object.getPrototypeOf(ontology)).filter((name) => name !== "constructor");
    expect(methods).toContain("get");
    // A method that maps two operations has a case for each, named after its operation.
    const mappedMethods = new Set([...mapped.keys()].map((test) => test.replace(/ \(.*\)$/, "")));
    expect(methods.map((name) => `ontology.${name}`).filter((method) => !mappedMethods.has(method))).toEqual([]);
  });

  for (const [method, c] of Object.entries(cases)) {
    if (c.gap) {
      it.fails(`${method} (expected to fail until ${c.gap})`, () => check(method, c));
    } else {
      it(method, () => check(method, c));
    }
  }
});

describe("reviews.decide, with the field of each action", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it.each([
    ["merge_into", { mergeInto: ENT3 }],
    ["skip", { skipReason: "Could be either" }],
  ] as const)("sends %s with its own field", async (action, options) => {
    stub.reset();
    await client().reviews.decide(ENT4, ENT1, action, options);
    expect(stub.requests[0]!.path).toBe(`/v1/reviews/${PAIR}/decision`);
    expect(stub.requests[0]!.body).toEqual({ sourceId: ENT4, targetId: ENT1, action, ...options });
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
  });
});

describe("Reads that NAMS cuts off", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it("getConversation without a limit leaves NAMS's default of 50, which two messages do not reach", async () => {
    stub.reset();
    const conv = await client().shortTerm.getConversation(CONV);
    expect(stub.requests[0]!.query).toEqual({});
    expect(conv.truncated).toBe(false);
  });

  it("getEntityGraph reads the truncated that NAMS sends, though two nodes are below its default limit of 250", async () => {
    stub.reset();
    const graph = await client().longTerm.getEntityGraph();
    expect(stub.requests[0]!.query).toEqual({});
    expect(graph.nodes).toHaveLength(2);
    expect(graph.truncated).toBe(true);
  });

  it("reviews.list without a limit leaves NAMS's default of 50, which two pairs do not reach", async () => {
    stub.reset();
    const page = await client().reviews.list();
    expect(stub.requests[0]!.query).toEqual({});
    expect(page.pairs).toHaveLength(2);
    expect(page.truncated).toBe(false);
  });

  it("listTraces without a limit sends none, so NAMS's default page size applies", async () => {
    stub.reset();
    const page = await client().reasoning.listTraces();
    expect(stub.requests).toHaveLength(1);
    expect(stub.requests[0]!.query).toEqual({});
    expect(page.traces).toHaveLength(1);
  });

  it("listConversations without a limit reads one page of NAMS's default size", async () => {
    stub.reset();
    const page = await client().shortTerm.listConversations();
    expect(stub.requests).toHaveLength(1);
    expect(stub.requests[0]!.query).toEqual({});
    expect(page.conversations).toHaveLength(1);
  });
});

describe("expandGraph, whose depth NAMS serves from 1 to 3", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it.each([0, 4, 1.5])("refuses depth %s before any request", async (depth) => {
    stub.reset();
    const call = client().longTerm.expandGraph(ENT1, [], { depth });
    await expect(call).rejects.toBeInstanceOf(ValidationError);
    await expect(call).rejects.toThrow("'depth' from 1 to 3");
    expect(stub.requests).toEqual([]);
  });

  it("sends no depth when none is given, so NAMS expands one hop", async () => {
    stub.reset();
    await client().longTerm.expandGraph(ENT1);
    expect(stub.requests[0]!.body).toEqual({ nodeId: ENT1, loadedIds: [] });
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
  });
});

describe("createApiKey, whose lifetime NAMS takes from 5 to 1440 minutes", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it.each([0, 4, 1441, 60.5, Number.NaN, Number.POSITIVE_INFINITY])(
    "refuses a lifetime of %s minutes before any request",
    async (expiresInMinutes) => {
      stub.reset();
      const call = client().auth.createApiKey({ label: "ci", category: "admin", expiresInMinutes });
      await expect(call).rejects.toBeInstanceOf(ValidationError);
      await expect(call).rejects.toThrow("'expires_in_minutes' from 5 to 1440");
      expect(stub.requests).toEqual([]);
    },
  );

  it.each([5, 1440])("sends a lifetime of %s minutes", async (expiresInMinutes) => {
    stub.reset();
    await client().auth.createApiKey({ label: "ci", category: "admin", expiresInMinutes });
    expect(stub.requests[0]!.body).toEqual({ label: "ci", category: "admin", expiresInMinutes });
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
  });

  it("sends no lifetime when none is given, so NAMS's 90 days apply, and takes a lifecycle key", async () => {
    stub.reset();
    await client().auth.createApiKey({ label: "ci", category: "lifecycle" });
    expect(stub.requests[0]!.body).toEqual({ label: "ci", category: "lifecycle" });
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
  });
});

describe("workspace.create, whose deadline NAMS takes from 5 to 1440 minutes", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it.each([-5, 0, 4, 1441, 60.5, Number.NaN, Number.POSITIVE_INFINITY])(
    "refuses a deadline of %s minutes before any request",
    async (deleteAfterMinutes) => {
      stub.reset();
      const call = client().workspace.create("travel", { deleteAfterMinutes });
      await expect(call).rejects.toBeInstanceOf(ValidationError);
      await expect(call).rejects.toThrow("'delete_after_minutes' from 5 to 1440");
      expect(stub.requests).toEqual([]);
    },
  );

  it.each([
    ["the shortest deadline", { deleteAfterMinutes: 5 }, { name: "travel", deleteAfterMinutes: 5 }],
    ["the longest deadline", { deleteAfterMinutes: 1440 }, { name: "travel", deleteAfterMinutes: 1440 }],
    ["no deadline when none is given", undefined, { name: "travel" }],
  ])("sends %s", async (_name, options, body) => {
    stub.reset();
    await client().workspace.create("travel", options);
    expect(stub.requests[0]!.body).toEqual(body);
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
  });
});

describe("addRelationship and bulkAddRelationships, whose confidence NAMS takes above 0 and at most 1", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it.each([0, -0.5, 1.5])("addRelationship refuses confidence %s before any request", async (confidence) => {
    stub.reset();
    const call = client().longTerm.addRelationship(ENT1, ENT2, "VISITED", { confidence });
    await expect(call).rejects.toBeInstanceOf(ValidationError);
    await expect(call).rejects.toThrow("confidence must be above 0 and at most 1");
    expect(stub.requests).toEqual([]);
  });

  it.each([0, -0.5, 1.5])("bulkAddRelationships refuses an item with confidence %s before any request", async (confidence) => {
    stub.reset();
    const call = client().longTerm.bulkAddRelationships([
      { sourceId: ENT1, targetId: ENT2, relationshipType: "VISITED", confidence: 0.8 },
      { sourceId: ENT1, targetId: ENT3, relationshipType: "admires", confidence },
    ]);
    await expect(call).rejects.toBeInstanceOf(ValidationError);
    await expect(call).rejects.toThrow("confidence must be above 0 and at most 1");
    expect(stub.requests).toEqual([]);
  });

  it("sends a confidence of 1 and one just above 0", async () => {
    stub.reset();
    await client().longTerm.addRelationship(ENT1, ENT2, "VISITED", { confidence: 1 });
    await client().longTerm.bulkAddRelationships([
      { sourceId: ENT1, targetId: ENT2, relationshipType: "VISITED", confidence: 1 },
      { sourceId: ENT1, targetId: ENT3, relationshipType: "admires", confidence: 0.001 },
    ]);
    expect(stub.requests.map((r) => r.body)).toEqual([
      { sourceId: ENT1, targetId: ENT2, relationshipType: "VISITED", confidence: 1 },
      {
        relationships: [
          { sourceId: ENT1, targetId: ENT2, relationshipType: "VISITED", confidence: 1 },
          { sourceId: ENT1, targetId: ENT3, relationshipType: "admires", confidence: 0.001 },
        ],
      },
    ]);
    expect(stub.requests.flatMap((r) => contract.validateRequest(r))).toEqual([]);
  });
});

describe("getRelatedEntities, whose depth NAMS serves from 1 to 3", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it.each([0, 4, 1.5])("refuses depth %s before any request", async (depth) => {
    stub.reset();
    const call = client().longTerm.getRelatedEntities(ENT1, { depth });
    await expect(call).rejects.toBeInstanceOf(ValidationError);
    await expect(call).rejects.toThrow("'depth' from 1 to 3");
    expect(stub.requests).toEqual([]);
  });

  it("sends depth 1 when none is given", async () => {
    stub.reset();
    await client().longTerm.getRelatedEntities(ENT1);
    expect(stub.requests[0]!.query).toEqual({ depth: "1" });
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
  });

  it("fails with NAMS's 404 for an entity that is unknown or outside the user's memory", async () => {
    stub.reset();
    const notFound = { error: "entity not found" };
    expect(contract.validateResponse("GET /v1/entities/{id}/related", 404, notFound)).toEqual([]);
    stub.replyOnce(404, notFound);
    const call = client().longTerm.getRelatedEntities(ENT1, { userId: "alice" });
    await expect(call).rejects.toMatchObject({ statusCode: 404, code: "entity not found" });
    await expect(call).rejects.toBeInstanceOf(TransportError);
  });
});

describe("searchMessages with a session and a user", () => {
  it("searches through POST /v1/messages/search, which takes both, since the session's route takes no user", async () => {
    stub.reset();
    const client = new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });
    const messages = await client.shortTerm.searchMessages("hotels", { sessionId: CONV, limit: 5, userId: "alice" });
    expect(stub.requests.map((r) => contract.operationOf(r))).toEqual(["POST /v1/messages/search"]);
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
    expect(stub.requests[0]!.body).toEqual({ query: "hotels", limit: 5, conversationId: CONV, userId: "alice" });
    expect(messages[0]).toMatchObject({ id: MSG1, conversationId: CONV });
  });
});

describe("mergeDuplicateEntities, which sends more than one operation", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it("merges and returns the entity that remains", async () => {
    stub.reset();
    const entity = await client().longTerm.mergeDuplicateEntities(ENT2, ENT1);
    expect(stub.requests.map((r) => contract.operationOf(r))).toEqual(["POST /v1/entities/{id}/merge"]);
    expect(stub.requests[0]!.path).toBe(`/v1/entities/${ENT2}/merge`);
    expect(stub.requests[0]!.body).toEqual({ targetId: ENT1 });
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
    expect(entity).toMatchObject({ id: ENT1, name: "Alice", type: "PERSON" });
  });

  it("names the entity that remains, which NAMS may have resolved from the target, with a PUT", async () => {
    stub.reset();
    const entity = await client().longTerm.mergeDuplicateEntities(ENT2, ENT3, { canonicalName: "Alice Smith" });
    expect(stub.requests.map((r) => contract.operationOf(r))).toEqual(["POST /v1/entities/{id}/merge", "PUT /v1/entities/{id}"]);
    expect(stub.requests[0]!.body).toEqual({ targetId: ENT3 });
    expect(stub.requests[1]!.path).toBe(`/v1/entities/${ENT1}`);
    expect(stub.requests[1]!.body).toEqual({ name: "Alice Smith" });
    for (const request of stub.requests) expect(contract.validateRequest(request)).toEqual([]);
    expect(entity).toMatchObject({ id: ENT1, name: "Alice Smith" });
  });
});

describe("addStep, which sends the operation that coverage.json maps to reasoning.recordStep", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it("sends the step under its trace and reads the step NAMS returns", async () => {
    stub.reset();
    const step = await client().reasoning.addStep(TRACE, {
      thought: "Look up hotels",
      action: "search_hotels",
      observation: "Found 3 hotels",
    });
    expect(stub.requests.map((r) => contract.operationOf(r))).toEqual(["POST /v1/reasoning/steps"]);
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
    expect(stub.requests[0]!.body).toEqual({
      traceId: TRACE,
      reasoning: "Look up hotels",
      actionTaken: "search_hotels",
      result: "Found 3 hotels",
    });
    expect(step).toEqual({
      id: STEP,
      traceId: TRACE,
      sessionId: CONV,
      stepNumber: 1,
      thought: "Look up hotels",
      action: "search_hotels",
      observation: "Found 3 hotels",
      toolCalls: [],
    });
  });

  it.each([
    ["thought", { action: "search_hotels" }],
    ["thought", { thought: "", action: "search_hotels" }],
    ["action", { thought: "Look up hotels" }],
    ["action", { thought: "Look up hotels", action: "" }],
  ])("refuses a step with no %s, which NAMS requires, before any request", async (missing, options) => {
    stub.reset();
    const call = client().reasoning.addStep(TRACE, options);
    await expect(call).rejects.toBeInstanceOf(ValidationError);
    await expect(call).rejects.toThrow(missing);
    expect(stub.requests).toEqual([]);
  });
});

describe("Workspace calls that NAMS refuses without a value the SDK takes as optional", () => {
  const client = () => new MemoryClient({ endpoint: `${stub.url}/v1`, apiKey: "nams_contract-test", transport: "rest" });

  it.each([
    ["neither email nor userId", { role: "developer" as const }],
    ["an empty email", { role: "developer" as const, email: "" }],
    ["both email and userId", { role: "developer" as const, email: "ivy@example.com", userId: IVY }],
  ])("refuses inviteMember with %s before any request", async (_, input) => {
    stub.reset();
    const call = client().workspace.inviteMember(input);
    await expect(call).rejects.toBeInstanceOf(ValidationError);
    await expect(call).rejects.toThrow("user_id");
    expect(stub.requests).toEqual([]);
  });

  it("invites by user id", async () => {
    stub.reset();
    await client().workspace.inviteMember({ userId: IVY, role: "viewer" });
    expect(stub.requests[0]!.body).toEqual({ user_id: IVY, role: "viewer" });
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
  });

  it("refuses a switch to an external database without its connection before any request", async () => {
    stub.reset();
    const call = client().workspace.switchDatabase("external");
    await expect(call).rejects.toBeInstanceOf(ValidationError);
    await expect(call).rejects.toThrow("connection");
    expect(stub.requests).toEqual([]);
  });

  it("switchDatabase reads the 202 of a managed database that is still starting, which provision continues", async () => {
    stub.reset();
    const accepted = {
      mode: "managed",
      status: "provisioning",
      retry: true,
      message: "Switched to managed; the database is still starting. Call POST /v1/workspace/provision to continue.",
    };
    expect(contract.validateResponse("PUT /v1/workspace/database", 202, accepted)).toEqual([]);
    stub.replyOnce(202, accepted);
    const result = await client().workspace.switchDatabase("managed");
    expect(result).toEqual(accepted);
  });

  it("switches to a managed database with no connection", async () => {
    stub.reset();
    await client().workspace.switchDatabase("managed");
    expect(stub.requests[0]!.body).toEqual({ mode: "managed" });
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
  });

  it("provisions without a snapshot", async () => {
    stub.reset();
    await client().workspace.provision();
    expect(stub.requests[0]!.body).toEqual({});
    expect(contract.validateRequest(stub.requests[0]!)).toEqual([]);
  });
});
