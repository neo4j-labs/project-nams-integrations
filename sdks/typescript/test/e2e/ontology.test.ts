/**
 * E2E ontology lifecycle against the hosted service (staging).
 *
 * Requires RUN_ISOLATED_ONTOLOGY_TESTS=1 in an exclusively owned test
 * workspace. Mutates workspace-global active-ontology state, so it snapshots
 * and restores the active version, and deletes the test clone afterward.
 */

import { it, expect, beforeAll, afterAll } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { TransportError } from "../../src/errors.js";
import type { ActiveOntology } from "../../src/ontology/index.js";
import { describeE2E, readE2ESetup } from "./e2e-setup.js";

const SETUP = readE2ESetup(process.env);
const ENDPOINT = SETUP.settings?.endpoint ?? "";
const API_KEY = SETUP.settings?.apiKey ?? "";
const WORKSPACE_ID = SETUP.settings?.workspaceId;
const describeOrSkip = describeE2E(
  SETUP.skipReason || process.env.RUN_ISOLATED_ONTOLOGY_TESTS === "1"
    ? SETUP
    : { skipReason: "RUN_ISOLATED_ONTOLOGY_TESTS is not 1" },
);

const TEMPLATE = "conservation";
const CLONE_NAME = `${TEMPLATE}-clone`;

describeOrSkip("ontology lifecycle (hosted)", () => {
  let client: MemoryClient | undefined;
  let before: ActiveOntology | undefined;
  const ownedIds = new Set<string>();
  const ownedVersions = new Map<string, string>();

  beforeAll(async () => {
    client = new MemoryClient({ endpoint: ENDPOINT, apiKey: API_KEY, workspaceId: WORKSPACE_ID });
    before = await client!.ontology.getActive();
    if (!before.versionId || !before.ontologyId || !before.revision ||
        !["strict", "permissive"].includes(before.validationMode ?? "")) {
      throw new Error("No authoritative prior binding; no ontology mutation is allowed");
    }
  });

  afterAll(async () => {
    if (!client) return;
    try {
      if (!before?.versionId || !before.validationMode) return;
      const active = await client!.ontology.getActive();
      const isPrior = active.versionId === before.versionId && active.validationMode === before.validationMode;
      const isOwned = active.versionId !== undefined && ownedVersions.has(active.versionId) &&
        ownedVersions.get(active.versionId) === active.validationMode;
      if (!isPrior && !isOwned) {
        throw new Error(`Unexpected active binding; retained ontology IDs ${[...ownedIds].join(", ")}`);
      }
      if (!isPrior) await client!.ontology.activate(before.versionId);
      expect(await client!.ontology.getActive()).toEqual(before);
      for (const id of ownedIds) {
        expect(await client!.ontology.getActive()).toEqual(before);
        await client!.ontology.delete(id);
        // The REST transport maps HTTP 404 to TransportError, not NotFoundError.
        const missing = client!.ontology.get(id);
        await expect(missing).rejects.toBeInstanceOf(TransportError);
        await expect(missing).rejects.toMatchObject({ statusCode: 404 });
      }
    } finally {
      await client.close();
    }
  });

  it("lists system templates", async () => {
    const names = (await client!.ontology.list()).map((o) => o.name);
    expect(names).toContain(TEMPLATE);
    expect(names).toContain("nams-default");
  });

  it("cloneTemplate → get → update → diff → activate → getActive → migrate", async () => {
    const existingIds = new Set((await client!.ontology.list()).map((item) => item.id));
    const v = await client!.ontology.cloneTemplate(TEMPLATE);
    expect(existingIds.has(v.ontologyId)).toBe(false);
    ownedIds.add(v.ontologyId);
    ownedVersions.set(v.id, v.validationMode);
    expect(v.revision).toBe(1);
    const typeCount = v.document?.entityTypes.length ?? 0;
    expect(typeCount).toBeGreaterThan(0);

    const detail = await client!.ontology.get(v.ontologyId);
    expect(detail.record).toMatchObject({ id: v.ontologyId, name: CLONE_NAME, isSystem: false });
    expect(detail.versions.map((version) => version.id)).toContain(v.id);

    const v2 = await client!.ontology.update({
      id: v.ontologyId,
      schema: v.document!,
      validationMode: "strict",
      message: "e2e: strict validation",
    });
    expect(v2).toMatchObject({ revision: 2, message: "e2e: strict validation" });
    expect(v2.document).toEqual(v.document); // every field of the schema is kept
    expect(await client!.ontology.getVersion(v.ontologyId, 1)).toMatchObject({ id: v.id, revision: 1, document: v.document });

    const diff = await client!.ontology.diff(v.ontologyId, 1, 2);
    expect(diff).toMatchObject({ fromRevision: 1, toRevision: 2 });
    expect(diff.entityTypes).toEqual({ added: [], removed: [], modified: [], renamed: [] });

    ownedVersions.set(v2.id, v2.validationMode);
    expect(await client!.ontology.getActive()).toEqual(before);
    await client!.ontology.activate(v2.id);
    const active = await client!.ontology.getActive();
    expect(active.document!.domain?.id).toBe(CLONE_NAME);
    expect(active.validationMode).toBe("strict");
    expect(active.revision).toBe(2);
    expect(active.versionId).toBe(v2.id);

    const label = v.document!.entityTypes[0]!.label;
    const job = await client!.ontology.migrate(v.ontologyId, {
      fromVersionId: v.id,
      toVersionId: v2.id,
      typeMappings: [{ from: label, to: label }],
      dryRun: true,
    });
    expect(job).toMatchObject({ ontologyId: v.ontologyId, spec: { fromVersionId: v.id, toVersionId: v2.id, dryRun: true } });
    const polled = await client!.ontology.getMigration(job.id);
    expect(polled).toMatchObject({ id: job.id, ontologyId: v.ontologyId });
  });

  it("importDocument converts an Arrows document without persisting it", async () => {
    const count = (await client!.ontology.list()).length;
    const draft = await client!.ontology.importDocument({
      format: "arrows",
      content: JSON.stringify({
        nodes: [
          { id: "n0", labels: ["Hotel"], properties: { stars: "integer" } },
          { id: "n1", labels: ["City"], properties: {} },
        ],
        relationships: [{ id: "r0", type: "LOCATED_IN", fromId: "n0", toId: "n1", properties: {} }],
      }),
    });
    expect(draft.detectedFormat).toBe("arrows");
    expect(draft.document?.entityTypes.map((e) => e.label)).toEqual(expect.arrayContaining(["Hotel", "City"]));
    expect((await client!.ontology.list()).length).toBe(count);
  });

  it("create persists a document as a new ontology", async () => {
    const draft = (await client!.ontology.getActive()).document!;
    const name = `e2e-created-${Date.now().toString(36)}`;
    const v = await client!.ontology.create({ schema: { ...draft, domain: { id: name, name } }, message: "e2e" });
    ownedIds.add(v.ontologyId);
    expect(v).toMatchObject({ revision: 1, message: "e2e" });
    expect(v.document?.domain).toMatchObject({ id: name, name });
    expect((await client!.ontology.list()).map((o) => o.name)).toContain(name);
  });

  it("listPendingTypes → mapPendingType maps a type that extraction met to a declared one", async () => {
    const name = `e2e-pending-${Date.now().toString(36)}`;
    const v = await client!.ontology.create({
      schema: { domain: { id: name, name }, entityTypes: [{ label: "Hotel", poleType: "LOCATION", properties: [] }], relationships: [] },
      validationMode: "permissive",
      message: "e2e: pending types",
    });
    ownedIds.add(v.ontologyId);
    ownedVersions.set(v.id, v.validationMode);
    await client!.ontology.activate(v.id);

    // A permissive ontology takes an entity of a type it does not declare, and queues the type.
    const entity = await client!.longTerm.addEntity(`Alpine Lodge ${name}`, "Lodge");
    try {
      const lodge = (await client!.ontology.listPendingTypes()).find((p) => p.label === "Lodge");
      expect(lodge).toMatchObject({ status: "pending", count: 1, versionId: v.id, firstSeenEntityId: entity.id });
      expect(await client!.ontology.listPendingTypes({ ontologyId: v.ontologyId })).toEqual([lodge]);

      const mapped = await client!.ontology.mapPendingType(v.ontologyId, lodge!.id, "Hotel");
      ownedVersions.set(mapped.id, mapped.validationMode);
      expect(mapped).toMatchObject({ ontologyId: v.ontologyId, revision: 2, validationMode: "permissive" });
      expect(mapped.document?.extractionAliases).toEqual({ Lodge: "Hotel" });
      expect(await client!.ontology.listPendingTypes({ ontologyId: v.ontologyId })).toEqual([{ ...lodge, status: "mapped" }]);
      expect((await client!.ontology.getActive()).versionId).toBe(v.id);
    } finally {
      await client!.longTerm.deleteEntity(entity.id);
    }
  }, 90_000);
});
