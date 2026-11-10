/**
 * E2E ontology lifecycle against the hosted service (staging).
 *
 * Requires MEMORY_ENDPOINT, MEMORY_API_KEY and RUN_ISOLATED_ONTOLOGY_TESTS=1
 * in an exclusively owned test workspace. Mutates workspace-global
 * active-ontology state, so it snapshots and restores the active version, and
 * deletes the test clone afterward. CI runs it after every other e2e job of
 * the run has finished.
 */

import { it, expect, beforeAll, afterAll } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { TransportError } from "../../src/errors.js";
import type { ActiveOntology } from "../../src/ontology/index.js";
import { describeE2E, readE2ESetup } from "./e2e-setup.js";

const SETUP = readE2ESetup(process.env, "tck-e2e-ts-ontology");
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

  it("clone → update (preserves schema) → activate → getActive", async () => {
    const existingIds = new Set((await client!.ontology.list()).map((item) => item.id));
    const v = await client!.ontology.clone(TEMPLATE);
    expect(existingIds.has(v.ontologyId)).toBe(false);
    ownedIds.add(v.ontologyId);
    ownedVersions.set(v.id, v.validationMode);
    expect(v.revision).toBe(1);
    const typeCount = v.document?.entityTypes.length ?? 0;
    expect(typeCount).toBeGreaterThan(0);

    const v2 = await client!.ontology.update({
      id: v.ontologyId,
      schema: v.document!,
      validationMode: "strict",
    });
    expect(v2.revision).toBe(2);
    expect(v2.document?.entityTypes.length).toBe(typeCount); // schema preserved

    ownedVersions.set(v2.id, v2.validationMode);
    expect(await client!.ontology.getActive()).toEqual(before);
    await client!.ontology.activate(v2.id);
    const active = await client!.ontology.getActive();
    expect(active.document.domain.id).toBe(CLONE_NAME);
    expect(active.validationMode).toBe("strict");
    expect(active.revision).toBe(2);
    expect(active.versionId).toBe(v2.id);
  });
});
