---
status: accepted
---

# Send PUT through the transport seam, without a LangChain4j adapter

> Amended by [ADR 0040](0040-merge-duplicate-entities-over-rest.md): `updateEntity` returns the Entity of the PUT's answer, with no GET afterwards.

NAMS has PUT operations, among them `PUT /v1/entities/{id}` and `PUT /v1/entities/{id}/feedback`, and the other five SDKs send them. The transport seam of [ADR 0024](0024-reuse-application-http-clients.md) carried only GET, POST and DELETE, so `updateEntity` and `setEntityFeedback` failed over REST with `NotSupportedException`. `HttpCall` now has a `put` factory with a body, next to `get`, `post` and `delete`, and the JDK, Spring `RestClient` and Spring `WebClient` adapters send it. Over REST, `updateEntity` sends `PUT /entities/{id}` with the name and description it is given and then reads the Entity with `GET /entities/{id}`, because NAMS answers the PUT with only a status. `setEntityFeedback` sends `PUT /entities/{id}/feedback` with `userScore` and `confirmed`, and returns the `id` and `updated` of the answer. The bridge transport is unchanged.

A custom `HttpTransport` now receives `"PUT"` as well as GET, POST and DELETE, with a `ByteArrayBody`. A transport that maps the method to a type of its own client, or rejects a method it does not know, has to handle PUT; otherwise both operations fail through it with a `MemoryClientException` that keeps the transport's exception as its cause. ADR 0024 makes no stability promise for the SPI, so this is a behaviour change of the existing SPI, not a new one.

The REST client sends a PUT again after an I/O error or a timeout in the transport, as it does a GET or a DELETE, so rule 2 of [ADR 0030](0030-type-rest-failures-and-retry-refusals.md) covers PUT. Both PUT routes set fields to the values sent, so a second send leaves the same state. A refusal that NAMS made before acting is retried for a PUT as for every other method.

The LangChain4j adapter, the `langChain4jHttpClient(HttpClient, Executor)` setter and the optional `langchain4j-http-client` dependency are removed. A LangChain4j `HttpClient` takes the method as its `HttpMethod` enum, which has only GET, POST and DELETE, so neither the adapter nor any LangChain4j `HttpClient` an application writes can send a PUT. The adapter also lost the headers of every non-2xx response, because LangChain4j throws them away, so it never saw `Retry-After` and the refusal retry of ADR 0030 never ran through it. A LangChain4j application supplies a JDK `HttpClient` through `jdkHttpClient(...)`, or a Spring client. LangChain4j 1.0+ stays a supported application framework: [ADR 0025](0025-select-jackson-major-at-runtime.md) selects the Jackson 2 that it brings, and the Jackson 2 classpath probe now runs on the JDK transport.

## Considered options

- **Keep the adapter, and refuse a PUT before sending** with a `NotSupportedException` that names the operation. Each PUT that the SDK maps later, such as the ontology update and the workspace settings, would fail on it too, and it would still lose `Retry-After`.
- **Send a PUT through another client**, such as a JDK one, when a LangChain4j client is configured. That request would skip the settings of the application's client, its logging, timeouts and proxy, which are why ADR 0024 reuses application clients.
- **Wait for LangChain4j to add PUT to `HttpMethod`.** The adapter would also need a higher LangChain4j floor, and it would still lose the headers of a non-2xx response.

This amends ADR 0024 and ADR 0030, and ADR 0021, ADR 0023 and ADR 0025 where they describe the LangChain4j adapter.
