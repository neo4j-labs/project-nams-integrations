# Adding a method to the R SDK

How an R method reaches its REST operation through the route table, and the
steps to add one, with an example: read it before you add or change a method
that the REST transport sends.

Paths are from `sdks/rlang/neo4j.nams`.

## Routes

A route in `rest_routes` (`R/rest_routes.R`) is `list(kind = "noop")` (sends
nothing), `list(kind = "unsupported")` (the REST transport stops with an
error), or `rest_route(method, path, path_params =, query =, body =, result =)`,
with `path` below `/v1` and the pinned spec's placeholders. A field map is a
named list, `list(sdk_name = "namsName")`, with the NAMS name as the pinned
spec spells it. `rest_nest(name, fields)` maps a nested object, or each object
of a list; `rest_object(map)` reads an object and `rest_list_of(key, map)` the
list of an envelope. A read keeps the order in which NAMS sent the fields. A
route that reshapes uses a function: `get_conversation` reverses the page
(`rest_conversation_messages`).

## Steps

1. Add the method's `contract_case()` to `cases` in
   `tests/testthat/test-contract.R`, keyed as the coverage manifest names it:
   `call`, `maps`, and `sent` for a body that carries user data.
2. Add its route to `rest_routes`.
3. Add the method to the R6 class of its namespace:
   `private$transport$request("<bridge_method>", list(…))`, then a `parse_…`
   helper from `R/models.R`.
4. Bridge transport: a REST-only method stops in `BridgeTransport$request`
   (`R/transport.R`) before any request, with a condition class of its own.
5. Add a changelog entry.

## Example: `short_term$create_conversation`

The contract test case:

```r
"short_term$create_conversation" = contract_case(
  function(c) c$short_term$create_conversation("alice", metadata = SENT_METADATA),
  maps = function(conv) {
    expect_equal(conv[c("id", "user_id", "workspace_id")], list(id = CONV, user_id = "alice", workspace_id = WS))
    expect_equal(conv$metadata, RETURNED_METADATA)
  },
  sent = function(body) expect_equal(body$metadata, SENT_METADATA)),
```

The route:

```r
create_conversation = rest_route("POST", "/conversations",
  body = list(user_id = "userId", metadata = "metadata"),
  result = rest_object(rest_conversation)),
```

The namespace method in `R/short_term.R`:

```r
create_conversation = function(user_id, metadata = NULL) {
  result <- private$transport$request("create_conversation", list(
    user_id = user_id,
    metadata = metadata
  ))
  parse_conversation(result)
},
```
