# Adding a method to the TypeScript SDK

How a TypeScript method reaches its REST operation through the route table, and
the steps to add one, with an example: read it before you add or change a
method that the REST transport sends.

Paths are from `sdks/typescript`.

## Routes

A route in `ROUTES` (`src/transport/rest-routes.ts`) is `"noop"` (sends
nothing), `"unsupported"` (the REST transport throws `NotSupportedError`), or
a `RestRoute`: `method`, `path` below `/v1` with the pinned spec's
placeholders, and `pathParams`, `query`, `body` and `result`. A `FieldMap` is
`{ sdkName: "namsName" }`, with the NAMS name as the pinned spec spells it.
`[namsName, map]` maps a nested object, or each object of a list, and
`listOf(key, map)` reads the list of an envelope. A route that reshapes uses a
function: `get_conversation` reverses the page. `pageLimit` clamps `limit`,
and `paginate` follows `next_cursor`. The ontology routes send the body that
`src/ontology/index.ts` builds (`prebuiltBody`).

## Steps

1. Add the method's case to `cases` in `test/contract/contract.test.ts`, keyed
   as the coverage manifest names it: `call`, `maps`, and `sent` for a body
   that carries user data.
2. Add its route to `ROUTES`.
3. Add the namespace method: `this.transport.request<Wire…>("<bridge_method>",
   params)`, then convert the wire value into the public type. Export new
   types from `src/index.ts`.
4. Bridge transport: a REST-only method throws `NotSupportedError` in
   `request` of `src/transport/bridge.ts`, before any request.
5. Add a changelog entry.

## Example: `shortTerm.createConversation`

The contract test case:

```ts
"shortTerm.createConversation": {
  call: (c) => c.shortTerm.createConversation({ userId: "alice", metadata: SENT_METADATA }),
  sent: (body) => expect(body.metadata).toEqual(SENT_METADATA),
  maps: (conv) => expect(conv).toMatchObject({ id: CONV, userId: "alice", workspaceId: WS, metadata: RETURNED_METADATA }),
},
```

The route, whose `result` is the `CONVERSATION` field map:

```ts
create_conversation: {
  method: "POST",
  path: "/conversations",
  body: { user_id: "userId", metadata: "metadata" },
  result: CONVERSATION,
},
```

The namespace method in `src/short-term/index.ts`:

```ts
const wire = await this.transport.request<WireConversation>("create_conversation", {
  user_id: options.userId,
  metadata: options.metadata,
});
return toConversation(wire);
```
