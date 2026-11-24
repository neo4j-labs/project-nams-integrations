import { beforeAll, describe, expect, it } from "vitest";
import { Contract, fixture } from "./harness.js";

const AUTH = { authorization: "Bearer nams_contract-test" };

describe("contract harness", () => {
  let contract: Contract;
  beforeAll(async () => {
    contract = await Contract.load();
  });

  it("accepts a request that the pinned spec declares", () => {
    const request = {
      method: "POST",
      path: "/v1/conversations/c-1/search",
      query: {},
      headers: { ...AUTH, "content-type": "application/json" },
      body: { query: "hotels", limit: 5 },
    };
    expect(contract.operationOf(request)).toBe("POST /v1/conversations/{id}/search");
    expect(contract.validateRequest(request)).toEqual([]);
  });

  it("rejects an undeclared body field, a wrong query type and an undeclared query parameter", () => {
    const search = {
      method: "POST",
      path: "/v1/conversations/c-1/search",
      query: {},
      headers: { ...AUTH, "content-type": "application/json" },
      body: { query: "hotels", threshold: 0.5 },
    };
    expect(contract.validateRequest(search).join("\n")).toContain("threshold");

    const list = { method: "GET", path: "/v1/conversations/c-1/messages", query: { limit: "many" }, headers: AUTH };
    expect(contract.validateRequest(list).join("\n")).toContain("limit");

    const keys = { method: "GET", path: "/v1/auth/api-keys", query: { workspace_id: "w-1" }, headers: AUTH };
    expect(contract.validateRequest(keys).join("\n")).toContain("workspace_id");
  });

  it("rejects a number at a bound that the spec marks exclusive, as OpenAPI 3.0 writes it", () => {
    const relationship = (confidence: number) => ({
      method: "POST",
      path: "/v1/relationships",
      query: {},
      headers: { ...AUTH, "content-type": "application/json" },
      body: { sourceId: "e-1", targetId: "e-2", relationshipType: "KNOWS", confidence },
    });
    expect(contract.validateRequest(relationship(0)).join("\n")).toContain("/confidence");
    expect(contract.validateRequest(relationship(1.5)).join("\n")).toContain("/confidence");
    expect(contract.validateRequest(relationship(1))).toEqual([]);
  });

  it("rejects a request without the Authorization header that the spec declares", () => {
    const request = { method: "GET", path: "/v1/conversations/c-1/messages", query: {}, headers: {} };
    expect(contract.validateRequest(request).join("\n")).toContain("Authorization");
  });

  it("rejects a request that no operation matches", () => {
    const request = { method: "GET", path: "/v1/nowhere", query: {}, headers: {} };
    expect(contract.validateRequest(request)).toEqual(["GET /v1/nowhere: no operation of the pinned spec matches"]);
  });

  it("accepts a fixture, and rejects a response body of the wrong shape", () => {
    const search = fixture("POST /v1/conversations/{id}/search");
    expect(contract.validateResponse(search.operation, search.status, search.body)).toEqual([]);
    expect(
      contract.validateResponse(search.operation, 200, { messages: [{ id: 1 }] }).join("\n"),
    ).toContain("/messages/0/id");
  });
});
