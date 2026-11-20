using System.Net;
using System.Net.Http;
using System.Text;
using System.Text.Json;
using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Neo4j.Nams.Transport;
using Xunit;

namespace Neo4j.Nams.Tests.Integration;

/// <summary>
/// Integration tests — RestTransport against a stub HttpMessageHandler.
/// Validates URL assembly, headers, the NAMS field names of a body, and response parsing.
/// </summary>
[Trait("Category", "Integration")]
public class RestTransportTests
{
    private const string Endpoint = "https://memory.test/v1";
    private const string ApiKey = "nams_test_key";

    private static (StubHandler handler, MemoryClient client) NewClient(StubResponse response)
    {
        var handler = new StubHandler(response);
        var http = new HttpClient(handler) { BaseAddress = new Uri(Endpoint) };
        // Build a RestTransport with the stub by routing through HttpClient via a derived class.
        var transport = new RestTransportWithHttpClient(Endpoint, ApiKey, http);
        var client = new MemoryClient(transport);
        return (handler, client);
    }

    [Fact]
    public async Task CreateConversation_SendsCamelCaseBodyAndParsesResponse()
    {
        var (handler, client) = NewClient(new StubResponse(
            HttpStatusCode.OK,
            "{\"id\":\"conv-1\",\"userId\":\"alice\",\"workspaceId\":\"ws\",\"createdAt\":\"2026-05-07T00:00:00Z\"}"));

        var conv = await client.ShortTerm.CreateConversationAsync("alice",
            metadata: new Dictionary<string, string> { ["source"] = "test" });

        Assert.Equal(HttpMethod.Post, handler.LastRequest!.Method);
        Assert.EndsWith("/conversations", handler.LastRequest.RequestUri!.AbsolutePath);
        Assert.Equal("Bearer nams_test_key", handler.LastRequest.Headers.Authorization!.ToString());
        Assert.Contains("\"userId\":\"alice\"", handler.LastBody);
        Assert.Equal("conv-1", conv.Id);
        Assert.Equal("ws", conv.WorkspaceId);
    }

    [Fact]
    public async Task GetContext_SubstitutesPathParam_ReturnsThreeTier()
    {
        var (handler, client) = NewClient(new StubResponse(
            HttpStatusCode.OK,
            "{\"reflections\":[{\"id\":\"r1\",\"conversationId\":\"conv-42\",\"content\":\"clarity\",\"createdAt\":\"2026-05-07T00:00:00Z\"}],\"observations\":[],\"recentMessages\":[{\"id\":\"m1\",\"role\":\"user\",\"content\":\"hi\"}]}"));

        var ctx = await client.ShortTerm.GetContextAsync("conv-42");

        Assert.EndsWith("/conversations/conv-42/context", handler.LastRequest!.RequestUri!.AbsolutePath);
        Assert.Equal(HttpMethod.Get, handler.LastRequest.Method);
        Assert.Single(ctx.Reflections);
        Assert.Single(ctx.RecentMessages);
    }

    [Fact]
    public async Task ListConversations_UnwrapsEnvelope()
    {
        var (_, client) = NewClient(new StubResponse(
            HttpStatusCode.OK,
            "{\"conversations\":[{\"id\":\"c1\",\"userId\":\"a\",\"createdAt\":\"2026-05-07T00:00:00Z\"},{\"id\":\"c2\",\"userId\":\"b\",\"createdAt\":\"2026-05-07T00:00:00Z\"}]}"));

        var convs = (await client.ShortTerm.ListConversationsAsync(limit: 10)).Conversations;

        Assert.Equal(2, convs.Count);
        Assert.Equal("c1", convs[0].Id);
        Assert.Equal("c2", convs[1].Id);
    }

    [Theory]
    [InlineData("{}", null)]
    [InlineData("{\"version\":{\"id\":\"ov_1\",\"ontology_id\":\"ont_1\",\"revision\":1}}", "ov_1")]
    public async Task GetActive_WithNoOntology_HasNoDocument(string body, string? versionId)
    {
        var (_, client) = NewClient(new StubResponse(HttpStatusCode.OK, body));

        var active = await client.Ontology.GetActiveAsync();

        Assert.Null(active.Document);
        Assert.Equal(versionId, active.VersionId);
    }

    [Fact]
    public async Task GetToolStats_WithoutAToolName_SendsNoFilter()
    {
        var (handler, client) = NewClient(new StubResponse(
            HttpStatusCode.OK,
            "{\"tools\":[{\"name\":\"lookup\",\"totalCalls\":1,\"successfulCalls\":1,\"failedCalls\":0,\"successRate\":1,\"avgDurationMs\":null}]}"));

        var stats = await client.Reasoning.GetToolStatsAsync();

        Assert.Equal("", handler.LastRequest!.RequestUri!.Query);
        var s = Assert.Single(stats);
        Assert.Equal(("lookup", 1, (double?)null, (string?)null), (s.Name, s.TotalCalls, s.AvgDurationMs, s.LastUsedAt));
    }

    [Fact]
    public async Task GetTraceWithSteps_ReadsATraceNamsDoesNotFindAsNull()
    {
        var (_, client) = NewClient(new StubResponse(HttpStatusCode.NotFound, "{\"error\":\"trace not found\"}"));

        Assert.Null(await client.Reasoning.GetTraceWithStepsAsync("trace-1"));
    }

    [Fact]
    public async Task GetTraceWithSteps_ThrowsAnyOtherFailure()
    {
        var (_, client) = NewClient(new StubResponse(HttpStatusCode.FailedDependency, "{\"error\":\"external_database_error\"}"));

        await Assert.ThrowsAsync<ExternalDatabaseException>(() => client.Reasoning.GetTraceWithStepsAsync("trace-1"));
    }

    [Fact]
    public async Task DownloadSkill_ReturnsTheZipBytes_OfTheServedVersionWhenNoneIsGiven()
    {
        byte[] zip = [0x50, 0x4b, 0x05, 0x06, .. new byte[18], 0xff];
        Uri? requested = null;
        var handler = new RecordingHandler(req =>
        {
            requested = req.RequestUri;
            var content = new ByteArrayContent(zip);
            content.Headers.ContentType = new System.Net.Http.Headers.MediaTypeHeaderValue("application/zip");
            return new HttpResponseMessage(HttpStatusCode.OK) { Content = content };
        });
        var http = new HttpClient(handler) { BaseAddress = new Uri(Endpoint) };
        var client = new MemoryClient(new RestTransportWithHttpClient(Endpoint, ApiKey, http));

        var bytes = await client.Skills.DownloadAsync("sk-1");

        Assert.Equal(("/v1/skills/sk-1/download", ""), (requested!.AbsolutePath, requested.Query));
        Assert.Equal(zip, bytes);
    }

    [Fact]
    public async Task SetEntityFeedback_PutsCamelCaseBody()
    {
        var (handler, client) = NewClient(new StubResponse(
            HttpStatusCode.OK, "{\"id\":\"e1\",\"updated\":true}"));

        var result = await client.LongTerm.SetEntityFeedbackAsync("e1", userScore: 0.95, confirmed: true);

        Assert.Equal(HttpMethod.Put, handler.LastRequest!.Method);
        Assert.EndsWith("/entities/e1/feedback", handler.LastRequest.RequestUri!.AbsolutePath);
        Assert.Contains("\"userScore\":0.95", handler.LastBody);
        Assert.Contains("\"confirmed\":true", handler.LastBody);
        Assert.True(result.Updated);
    }

    private const string Merged = "{\"id\":\"e1\",\"resolution\":\"merged\",\"merged_into\":\"e1\",\"confidence\":0.93}";

    private static (List<string> sent, MemoryClient client) NewClient(params (HttpStatusCode status, string body)[] replies)
    {
        var sent = new List<string>();
        var handler = new RecordingHandler(req =>
        {
            var (status, body) = replies[Math.Min(sent.Count, replies.Length - 1)];
            sent.Add($"{req.Method} {req.RequestUri!.PathAndQuery}");
            return new HttpResponseMessage(status) { Content = new StringContent(body, Encoding.UTF8, "application/json") };
        });
        var http = new HttpClient(handler) { BaseAddress = new Uri(Endpoint) };
        return (sent, new MemoryClient(new RestTransportWithHttpClient(Endpoint, ApiKey, http)));
    }

    [Theory]
    [InlineData(HttpStatusCode.OK, "{\"id\":\"e1\",\"name\":\"Alice\",\"type\":\"person\",\"description\":\"A traveller\"}", "Alice", "person", "A traveller")]
    [InlineData(HttpStatusCode.NotFound, "{\"error\":\"entity not found\"}", "Alice Smith", "PERSON", null)]
    public async Task AddEntity_ReportsAMergeWithTheExistingEntity(HttpStatusCode status, string canonical,
        string name, string type, string? description)
    {
        var (sent, client) = NewClient((HttpStatusCode.OK, Merged), (status, canonical));

        var e = await client.LongTerm.AddEntityAsync("Alice Smith", "PERSON");

        Assert.Equal(new[] { "POST /v1/entities", "GET /v1/entities/e1" }, sent);
        Assert.Equal(("e1", name, type, description), (e.Id, e.Name, e.Type, e.Description));
        Assert.Equal(("merged", "e1", (double?)0.93),
            (e.Resolution!.Outcome, e.Resolution.MergedInto, e.Resolution.Confidence));
    }

    [Fact]
    public async Task AddEntity_ReadsTheMergedEntityInTheMemoryOfTheUsersAdd()
    {
        var (sent, client) = NewClient((HttpStatusCode.OK, Merged), (HttpStatusCode.NotFound, "{\"error\":\"entity not found\"}"));

        var e = await client.LongTerm.AddEntityAsync("Alice Smith", "PERSON", userId: "alice");

        Assert.Equal(new[] { "POST /v1/entities", "GET /v1/entities/e1?userId=alice" }, sent);
        Assert.Equal("alice", e.UserId);
    }

    [Fact]
    public async Task AddEntity_ReportsNoResolutionForACreatedAnswer()
    {
        var (sent, client) = NewClient((HttpStatusCode.Created,
            "{\"id\":\"e2\",\"name\":\"Alice Smith\",\"type\":\"PERSON\",\"resolution\":\"review_pending\",\"duplicate_of\":\"e1\"}"));

        var e = await client.LongTerm.AddEntityAsync("Alice Smith", "PERSON");

        Assert.Equal(new[] { "POST /v1/entities" }, sent);
        Assert.Equal(("e2", "Alice Smith"), (e.Id, e.Name));
        Assert.Null(e.Resolution);
    }

    [Fact]
    public async Task AddEntity_FailsWhenTheMergedEntityCannotBeRead()
    {
        var (_, client) = NewClient((HttpStatusCode.OK, Merged),
            (HttpStatusCode.InternalServerError, "{\"error\":\"internal\"}"));

        var ex = await Assert.ThrowsAsync<TransportException>(() =>
            client.LongTerm.AddEntityAsync("Alice Smith", "PERSON"));
        Assert.Equal(500, ex.StatusCode);
    }

    [Theory]
    [InlineData("{\"entities\":[{\"id\":\"e1\",\"name\":\"Acme Corp\",\"matchKind\":\"name\"},{\"id\":\"e2\",\"name\":\"ACME\",\"matchKind\":\"alias\"}]}", "e1")]
    [InlineData("{\"entities\":[]}", null)]
    public async Task GetEntityByName_ReturnsTheBestMatchOrNull(string matches, string? expectedId)
    {
        var (handler, client) = NewClient(new StubResponse(HttpStatusCode.OK, matches));

        var entity = await client.LongTerm.GetEntityByNameAsync("Acme Corporation");

        Assert.Equal(HttpMethod.Get, handler.LastRequest!.Method);
        Assert.Equal("/v1/entities/by-name?name=Acme+Corporation", handler.LastRequest.RequestUri!.PathAndQuery);
        Assert.Equal(expectedId, entity?.Id);
    }

    [Fact]
    public async Task MergeDuplicateEntities_FailsWithThePutsErrorAndUndoesNothing()
    {
        var (sent, client) = NewClient(
            (HttpStatusCode.OK, "{\"status\":\"merged\",\"sourceId\":\"e2\",\"targetId\":\"e1\",\"entity\":{\"id\":\"e1\",\"name\":\"Alice\",\"type\":\"PERSON\"}}"),
            ((HttpStatusCode)424, "{\"error\":\"external_db_error\"}"));

        var ex = await Assert.ThrowsAsync<ExternalDatabaseException>(() =>
            client.LongTerm.MergeDuplicateEntitiesAsync("e2", "e1", "Alice Smith"));

        Assert.Equal((424, "external_db_error"), (ex.StatusCode, ex.Code));
        Assert.Equal(new[] { "POST /v1/entities/e2/merge", "PUT /v1/entities/e1" }, sent);
    }

    [Fact]
    public async Task CypherQuery_SendsParams()
    {
        var (handler, client) = NewClient(new StubResponse(
            HttpStatusCode.OK,
            "{\"columns\":[\"name\"],\"rows\":[{\"name\":\"Alice\"}]}"));

        var result = await client.Query.CypherAsync(
            "MATCH (n) RETURN n.name AS name LIMIT $n",
            new Dictionary<string, object?> { ["n"] = 1 });

        Assert.EndsWith("/query", handler.LastRequest!.RequestUri!.AbsolutePath);
        Assert.Contains("MATCH", handler.LastBody);
        Assert.Equal(new[] { "name" }, result.Columns.ToArray());
        Assert.Equal("Alice", result.Rows.Single()["name"]?.ToString());
    }

    [Fact]
    public async Task GetConversation_ReturnsNewestFirstListingInInsertionOrder()
    {
        var (_, client) = NewClient(new StubResponse(
            HttpStatusCode.OK,
            "{\"messages\":[{\"id\":\"m2\",\"role\":\"assistant\",\"content\":\"second\"},{\"id\":\"m1\",\"role\":\"user\",\"content\":\"first\"}]}"));

        var conv = await client.ShortTerm.GetConversationAsync("conv-1");

        Assert.Equal(new[] { "first", "second" }, conv.Messages.Select(m => m.Content).ToArray());
    }

    [Fact]
    public async Task SearchMessages_OmitsUnsetThreshold()
    {
        var (handler, client) = NewClient(new StubResponse(HttpStatusCode.OK, "{\"messages\":[]}"));

        await client.ShortTerm.SearchMessagesAsync("nobel", sessionId: "conv-1");

        Assert.DoesNotContain("threshold", handler.LastBody);
    }

    [Fact]
    public async Task SearchMessages_KeepsResultsAtOrAboveTheThresholdAndThoseWithoutAScore()
    {
        var (handler, client) = NewClient(new StubResponse(HttpStatusCode.OK,
            "{\"messages\":[{\"id\":\"m1\",\"score\":0.9},{\"id\":\"m2\",\"score\":0.2},"
            + "{\"id\":\"m3\",\"score\":0.5},{\"id\":\"m4\"}]}"));

        var found = await client.ShortTerm.SearchMessagesAsync("nobel", sessionId: "conv-1", threshold: 0.5);

        Assert.Equal(new[] { "m1", "m3", "m4" }, found.Select(m => m.Id).ToArray());
        Assert.DoesNotContain("threshold", handler.LastBody);
    }

    [Fact]
    public async Task Status401_RaisesAuthenticationError()
    {
        var (_, client) = NewClient(new StubResponse(
            HttpStatusCode.Unauthorized, "{\"error\":\"bad token\"}"));

        await Assert.ThrowsAsync<AuthenticationException>(() =>
            client.ShortTerm.ListConversationsAsync());
    }

    [Fact]
    public async Task Status500_RaisesTransportError()
    {
        var (_, client) = NewClient(new StubResponse(
            HttpStatusCode.InternalServerError, "{\"error\":\"boom\"}"));

        var ex = await Assert.ThrowsAsync<TransportException>(() =>
            client.ShortTerm.CreateConversationAsync("alice"));
        Assert.Equal(500, ex.StatusCode);
    }

    [Fact]
    public async Task LegacyMethod_ThrowsNotSupported()
    {
        var (_, client) = NewClient(new StubResponse(HttpStatusCode.OK, "{}"));
        await Assert.ThrowsAsync<NotSupportedException>(() =>
            client.LongTerm.AddPreferenceAsync("style", "concise"));
    }

    [Fact]
    public async Task ClearAllData_DeletesAgainWhileNamsAnswersIncomplete()
    {
        var statuses = new Queue<string>(["incomplete", "incomplete", "deleted"]);
        var sent = new List<string>();
        var handler = new RecordingHandler(req =>
        {
            sent.Add($"{req.Method} {req.RequestUri!.AbsolutePath}");
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent(
                    $"{{\"status\":\"{statuses.Dequeue()}\",\"deleted\":{{\"conversations\":1}}}}",
                    Encoding.UTF8, "application/json"),
            };
        });
        var http = new HttpClient(handler) { BaseAddress = new Uri(Endpoint) };
        var client = new MemoryClient(new RestTransportWithHttpClient(Endpoint, ApiKey, http));

        await client.ClearAllDataAsync();

        Assert.Equal(Enumerable.Repeat("DELETE /v1/memory/all", 3), sent);
    }

    [Fact]
    public async Task DeleteUserMemory_DeletesAgainWhileNamsAnswersIncomplete_AndAddsUpTheCounts()
    {
        var replies = new Queue<string>([
            """{"status":"incomplete","userId":"alice","deleted":{"conversations":1,"messages":40}}""",
            """{"status":"incomplete","userId":"alice","deleted":{"messages":40,"toolCalls":3}}""",
            """{"status":"deleted","userId":"alice","deleted":{"messages":1,"entities":2}}""",
        ]);
        var sent = new List<string>();
        var handler = new RecordingHandler(req =>
        {
            sent.Add($"{req.Method} {req.RequestUri!.PathAndQuery}");
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent(replies.Dequeue(), Encoding.UTF8, "application/json"),
            };
        });
        var http = new HttpClient(handler) { BaseAddress = new Uri(Endpoint) };
        var client = new MemoryClient(new RestTransportWithHttpClient(Endpoint, ApiKey, http));

        var result = await client.DeleteUserMemoryAsync("alice");

        Assert.Equal(Enumerable.Repeat("DELETE /v1/memory?userId=alice", 3), sent);
        Assert.Equal("alice", result.UserId);
        Assert.Equal((1, 81, 2, 3, 0), (result.Deleted.Conversations, result.Deleted.Messages, result.Deleted.Entities,
            result.Deleted.ToolCalls, result.Deleted.Relationships));
    }

    [Fact]
    public async Task TokenProvider_CalledPerRequest()
    {
        var calls = 0;
        Task<string> Provider(CancellationToken ct)
        {
            calls++;
            return Task.FromResult($"token-{calls}");
        }

        var observed = new List<string?>();
        var handler = new RecordingHandler(req =>
        {
            observed.Add(req.Headers.Authorization?.ToString());
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent("{\"conversations\":[]}", Encoding.UTF8, "application/json"),
            };
        });
        var http = new HttpClient(handler) { BaseAddress = new Uri(Endpoint) };
        var transport = new RestTransportWithHttpClient(Endpoint, apiKey: null, http: http, tokenProvider: Provider);
        var client = new MemoryClient(transport);

        await client.ShortTerm.ListConversationsAsync();
        await client.ShortTerm.ListConversationsAsync();

        Assert.Equal(2, calls);
        Assert.Equal("Bearer token-1", observed[0]);
        Assert.Equal("Bearer token-2", observed[1]);
    }

    // ------------------------------------------------------------------
    // Test helpers
    // ------------------------------------------------------------------

    private record StubResponse(HttpStatusCode Status, string Body);

    private class StubHandler : HttpMessageHandler
    {
        public HttpRequestMessage? LastRequest;
        public string LastBody = "";
        private readonly StubResponse _resp;

        public StubHandler(StubResponse resp) { _resp = resp; }

        protected override async Task<HttpResponseMessage> SendAsync(
            HttpRequestMessage request, CancellationToken cancellationToken)
        {
            LastRequest = request;
            if (request.Content != null)
            {
                LastBody = await request.Content.ReadAsStringAsync(cancellationToken);
            }
            return new HttpResponseMessage(_resp.Status)
            {
                Content = new StringContent(_resp.Body, Encoding.UTF8, "application/json"),
            };
        }
    }

    private class RecordingHandler : HttpMessageHandler
    {
        private readonly Func<HttpRequestMessage, HttpResponseMessage> _fn;
        public RecordingHandler(Func<HttpRequestMessage, HttpResponseMessage> fn) { _fn = fn; }

        protected override Task<HttpResponseMessage> SendAsync(
            HttpRequestMessage request, CancellationToken cancellationToken)
        {
            return Task.FromResult(_fn(request));
        }
    }

    /// <summary>RestTransport variant that injects a pre-built HttpClient (for testing).</summary>
    private class RestTransportWithHttpClient : ITransport
    {
        private readonly RestTransport _inner;

        public RestTransportWithHttpClient(string endpoint, string? apiKey, HttpClient http,
            TokenProvider? tokenProvider = null)
        {
            // We can't replace HttpClient on the existing RestTransport, so
            // we build a new RestTransport pointing at the BaseAddress of
            // the supplied HttpClient. Tests rely on the BaseAddress being
            // the same Endpoint string.
            _inner = new RestTransport(endpoint, apiKey, TimeSpan.FromSeconds(30), tokenProvider);
            // Replace the private _httpClient field.
            var field = typeof(RestTransport).GetField("_httpClient",
                System.Reflection.BindingFlags.NonPublic | System.Reflection.BindingFlags.Instance)!;
            field.SetValue(_inner, http);
        }

        public Task<T?> RequestAsync<T>(string method, Dictionary<string, object?>? parameters = null,
            CancellationToken ct = default) => _inner.RequestAsync<T>(method, parameters, ct);

        public Task RequestAsync(string method, Dictionary<string, object?>? parameters = null,
            CancellationToken ct = default) => _inner.RequestAsync(method, parameters, ct);

        public Task ConnectAsync(CancellationToken ct = default) => _inner.ConnectAsync(ct);

        public Task CloseAsync(CancellationToken ct = default) => _inner.CloseAsync(ct);
    }
}
