# Adding a method to the Go SDK

How a Go method reaches its REST operation through the route table, and the
steps to add one, with an example: read it before you add or change a method
that the REST transport sends.

Paths are from `sdks/go`.

## Routes

A route in `restRoutes` (`nams/rest_routes.go`) is `noopRoute` (sends
nothing), `unsupportedRoute` (the REST transport returns `*NotSupportedError`),
or a `&restRoute{}`: `method`, `path` below `/v1` with the pinned spec's
placeholders, `pathParams`, `query`, `body` and `result`. A `fieldMap` is
`fieldMap{"sdk_name": "namsName"}`, with the NAMS name as the pinned spec
spells it. `nest{name, fields}` maps a nested object, or each object of a list;
`object(map)` reads an object and `listOf(key, map)` the list of an envelope.
A route that reshapes uses a function: `get_conversation` reverses the page
(`conversationMessages`).

## Steps

1. Add the method's case to `contractCases` in `nams/contract_test.go`, keyed
   as the coverage manifest names it: `call`, `maps`, and `sent` for a body
   that carries user data.
2. Add its route to `restRoutes`.
3. Add the namespace method: `s.transport.Call(ctx, "<bridge_method>", params,
   &result)`, with a params struct for optional arguments and a result type in
   `nams/types.go` whose json tags match the route's result.
4. Bridge transport: a REST-only method returns `*NotSupportedError` in
   `bridgeTransport.Call` (`nams/transport_bridge.go`), before any request.
5. Add a changelog entry, and the method to the API Reference in `README.md`.

## Example: `ShortTerm.CreateConversation`

The contract test case:

```go
"ShortTerm.CreateConversation": {
	call: func(ctx context.Context, c *Client) (interface{}, error) {
		return c.ShortTerm.CreateConversation(ctx, CreateConversationParams{UserID: "alice", Metadata: sentMetadata})
	},
	sent: func(t testing.TB, body map[string]interface{}) {
		expectEqual(t, "metadata", body["metadata"], sentMetadata)
	},
	maps: func(t testing.TB, r interface{}) {
		conv := r.(*Conversation)
		expectEqual(t, "conversation", []string{conv.ID, conv.UserID, conv.WorkspaceID}, []string{cConv, "alice", cWS})
		expectEqual(t, "metadata", conv.Metadata, returnedMetadata)
	},
},
```

The route:

```go
"create_conversation": {method: http.MethodPost, path: "/conversations",
	body:   fieldMap{"user_id": "userId", "metadata": "metadata"},
	result: object(conversationFields)},
```

The namespace method in `nams/shortterm.go` sends it:

```go
var result Conversation
if err := s.transport.Call(ctx, "create_conversation", params, &result); err != nil {
	return nil, err
}
return &result, nil
```
