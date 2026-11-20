/**
 * Unit tests — WorkspaceClient.
 */

import { describe, expect, it, vi } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError } from "../../src/errors.js";

const connection = { uri: "neo4j+s://db.example.com", username: "nams", password: "secret" };

describe("WorkspaceClient", () => {
  it.each([
    ["create", (c: MemoryClient) => c.workspace.create("travel")],
    ["list", (c: MemoryClient) => c.workspace.list()],
    ["get", (c: MemoryClient) => c.workspace.get()],
    ["rename", (c: MemoryClient) => c.workspace.rename("travel")],
    ["delete", (c: MemoryClient) => c.workspace.delete()],
    ["provision", (c: MemoryClient) => c.workspace.provision()],
    ["reprovision", (c: MemoryClient) => c.workspace.reprovision()],
    ["listArchives", (c: MemoryClient) => c.workspace.listArchives()],
    ["listMembers", (c: MemoryClient) => c.workspace.listMembers()],
    ["inviteMember", (c: MemoryClient) => c.workspace.inviteMember({ email: "ivy@example.com", role: "viewer" })],
    ["removeMember", (c: MemoryClient) => c.workspace.removeMember("u-1")],
    ["listInvitations", (c: MemoryClient) => c.workspace.listInvitations()],
    ["revokeInvitation", (c: MemoryClient) => c.workspace.revokeInvitation("i-1")],
    ["listMyInvitations", (c: MemoryClient) => c.workspace.listMyInvitations()],
    ["acceptInvitation", (c: MemoryClient) => c.workspace.acceptInvitation("i-1")],
    ["declineInvitation", (c: MemoryClient) => c.workspace.declineInvitation("i-1")],
    ["leave", (c: MemoryClient) => c.workspace.leave("ws-1")],
    ["getDatabase", (c: MemoryClient) => c.workspace.getDatabase()],
    ["switchDatabase", (c: MemoryClient) => c.workspace.switchDatabase("external", connection)],
    ["testDatabaseConnection", (c: MemoryClient) => c.workspace.testDatabaseConnection(connection)],
    ["revealDatabaseCredentials", (c: MemoryClient) => c.workspace.revealDatabaseCredentials()],
    ["getResolutionConfig", (c: MemoryClient) => c.workspace.getResolutionConfig()],
    ["setResolutionConfig", (c: MemoryClient) => c.workspace.setResolutionConfig({ topK: 10 })],
    ["getRelationsConfig", (c: MemoryClient) => c.workspace.getRelationsConfig()],
    ["setRelationsConfig", (c: MemoryClient) => c.workspace.setRelationsConfig({ allowedTypes: ["WORKS_AT"] })],
  ])("%s is not supported on the bridge transport, and sends nothing", async (_, call) => {
    const fetch = vi.spyOn(globalThis, "fetch");
    try {
      const client = new MemoryClient({ endpoint: "http://localhost:3001", transport: "bridge" });
      await expect(call(client)).rejects.toBeInstanceOf(NotSupportedError);
      expect(fetch).not.toHaveBeenCalled();
    } finally {
      fetch.mockRestore();
    }
  });
});
