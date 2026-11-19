using System.Net;
using System.Net.Sockets;
using System.Text;
using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Integration;

/// <summary>REST failures as typed exceptions, and when the client sends a request again.</summary>
[Trait("Category", "Integration")]
public class ErrorsAndRetryTests
{
    [Fact]
    public async Task ForbiddenIsAnAuthenticationExceptionOfItsOwnKind()
    {
        using var server = new ReplyServer(new Reply(403, """{"error":"not a member of workspace"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<ForbiddenException>(() => client.ShortTerm.ListConversationsAsync());

        Assert.IsAssignableFrom<AuthenticationException>(ex);
    }

    [Fact]
    public async Task AnAuthenticationExceptionCarriesTheStatusAndBody()
    {
        using var server = new ReplyServer(new Reply(403, """{"error":"not a member of workspace"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAnyAsync<AuthenticationException>(() => client.ShortTerm.ListConversationsAsync());

        Assert.Equal(403, ex.StatusCode);
        Assert.Equal("""{"error":"not a member of workspace"}""", ex.ResponseBody);
        Assert.Equal("list_conversations failed: HTTP 403: not a member of workspace", ex.Message);
    }

    [Fact]
    public async Task ConnectThrowsForbiddenOnA403()
    {
        using var server = new ReplyServer(new Reply(403, """{"error":"not a member of workspace"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<ForbiddenException>(() => client.ConnectAsync());

        Assert.Equal(403, ex.StatusCode);
    }

    [Fact]
    public async Task ConnectThrowsBadRequestOnA400AsNamsAnswersAnAdminKeyThatNamesNoWorkspace()
    {
        using var server = new ReplyServer(new Reply(400, """{"error":"workspace_id required"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<BadRequestException>(() => client.ConnectAsync());

        Assert.Equal(400, ex.StatusCode);
        Assert.Equal("workspace_id required", ex.Code);
        Assert.Equal("""{"error":"workspace_id required"}""", ex.ResponseBody);
        Assert.Equal("connect failed: HTTP 400: workspace_id required", ex.Message);
    }

    public static TheoryData<int, string, Type> StatusTypes => new()
    {
        { 400, """{"error":"bad_request","message":"limit must be a number"}""", typeof(BadRequestException) },
        { 409, """{"error":"database_unavailable","message":"workspace database is unavailable"}""", typeof(ConflictException) },
        { 422, """{"error":"cross_user_merge","message":"entities belong to different users"}""", typeof(UnprocessableEntityException) },
        { 424, """{"error":"external_database_error","message":"the workspace database refused the connection"}""", typeof(ExternalDatabaseException) },
        { 429, """{"error":"rate_limited","message":"too many requests"}""", typeof(RateLimitException) },
        { 503, """{"error":"user_partition_not_ready","message":"partition is not ready","workspaceId":"ws-1"}""", typeof(ServiceUnavailableException) },
        { 500, """{"error":"internal","message":"unexpected failure"}""", typeof(TransportException) },
    };

    [Theory]
    [MemberData(nameof(StatusTypes))]
    public async Task EachStatusThrowsItsOwnType(int status, string body, Type expected)
    {
        using var server = new ReplyServer(new Reply(status, body));
        using var client = server.Client();

        var ex = await Assert.ThrowsAnyAsync<TransportException>(() => client.ShortTerm.ListConversationsAsync());

        Assert.Equal(expected, ex.GetType());
        Assert.Equal(status, ex.StatusCode);
    }

    [Fact]
    public async Task ATypeTheActiveOntologyDoesNotDeclareIsASchemaViolation()
    {
        const string body = """{"error":"schema_violation","message":"Type \"Spaceship\" is not declared in the active ontology (revision 2)","declared_types":["Person","Hotel"]}""";
        using var server = new ReplyServer(new Reply(422, body));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<UnprocessableEntityException>(() => client.LongTerm.AddEntityAsync("Enterprise", "Spaceship"));

        Assert.Equal((422, "schema_violation", body), (ex.StatusCode, ex.Code, ex.ResponseBody));
    }

    [Fact]
    public async Task A401NamesTheMethodStatusCodeAndText()
    {
        using var server = new ReplyServer(new Reply(401, """{"error":"unauthorized","message":"invalid API key"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<AuthenticationException>(() => client.ShortTerm.ListConversationsAsync());

        Assert.Equal("list_conversations failed: HTTP 401: unauthorized: invalid API key", ex.Message);
    }

    [Fact]
    public async Task ABodyThatSaysNothingNamesOnlyTheMethodAndStatus()
    {
        using var server = new ReplyServer(new Reply(500, "upstream broke"));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<TransportException>(() => client.ShortTerm.ListConversationsAsync());

        Assert.Equal("list_conversations failed: HTTP 500", ex.Message);
    }

    [Fact]
    public async Task A404StaysANotFoundException()
    {
        using var server = new ReplyServer(new Reply(404, """{"error":"conversation not found"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<NotFoundException>(() => client.ShortTerm.DeleteConversationAsync("c-1"));

        Assert.Equal("delete_conversation failed: HTTP 404: conversation not found", ex.Message);
    }

    [Fact]
    public async Task ATransportExceptionCarriesTheServicesCode()
    {
        using var server = new ReplyServer(new Reply(409,
            """{"error":"database_unavailable","message":"workspace database is unavailable"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<ConflictException>(() => client.ShortTerm.ListConversationsAsync());

        Assert.Equal("database_unavailable", ex.Code);
    }

    [Fact]
    public async Task ACodeFieldIsTheCodeWhenErrorIsFreeText()
    {
        using var server = new ReplyServer(new Reply(409,
            """{"code":"database_busy","error":"the workspace database is busy"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<ConflictException>(() => client.ShortTerm.ListConversationsAsync());

        Assert.Equal("database_busy", ex.Code);
    }

    [Fact]
    public async Task TheMessageGivesTheStatusCodeAndText()
    {
        using var server = new ReplyServer(new Reply(409,
            """{"error":"database_unavailable","message":"workspace database is unavailable"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<ConflictException>(() => client.ShortTerm.ListConversationsAsync());

        Assert.Equal(
            "list_conversations failed: HTTP 409: database_unavailable: workspace database is unavailable",
            ex.Message);
    }

    [Fact]
    public async Task InvalidLimitCarriesTheMostTheServiceReturns()
    {
        using var server = new ReplyServer(new Reply(400,
            """{"error":"invalid_limit","message":"limit must be at most 100","max":100}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<InvalidLimitException>(() => client.ShortTerm.ListConversationsAsync(limit: 500));

        Assert.IsAssignableFrom<BadRequestException>(ex);
        Assert.Equal(100, ex.Max);
    }

    [Fact]
    public async Task InvalidLimitWithAMaxThatIsNotANumberHasNoMax()
    {
        using var server = new ReplyServer(new Reply(400,
            """{"error":"invalid_limit","message":"limit is too large","max":"lots"}"""));
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<InvalidLimitException>(() => client.ShortTerm.ListConversationsAsync(limit: 500));

        Assert.Null(ex.Max);
    }

    [Fact]
    public async Task RetryAfterIsReadInSeconds()
    {
        using var server = new ReplyServer(new Reply(429, """{"error":"rate_limited","message":"too many requests"}""")
        {
            Headers = { ["Retry-After"] = "3600" },
        });
        using var client = server.Client();

        var ex = await Assert.ThrowsAsync<RateLimitException>(() => client.ShortTerm.ListConversationsAsync());

        Assert.Equal(TimeSpan.FromHours(1), ex.RetryAfter);
    }

    private const string Conversation = "11111111-1111-1111-1111-111111111111";

    private static readonly Reply MessageCreated = new(201,
        """{"id":"22222222-2222-2222-2222-222222222222","conversationId":"11111111-1111-1111-1111-111111111111","role":"user","content":"Find hotels in Zermatt","createdAt":"2026-11-12T00:00:00Z"}""");

    private static Reply Refusal(int status, string code, string? retryAfter = null)
    {
        var reply = new Reply(status, $$"""{"error":"{{code}}","message":"refused: {{code}}"}""");
        if (retryAfter != null) reply.Headers["Retry-After"] = retryAfter;
        return reply;
    }

    private static Task<Message> AddMessage(MemoryClient client, CancellationToken ct = default) =>
        client.ShortTerm.AddMessageAsync(Conversation, MessageRole.User, "Find hotels in Zermatt", ct: ct);

    [Fact]
    public async Task SendsAPostAgainAfterARefusalMadeBeforeActing()
    {
        using var server = new ReplyServer(Refusal(503, "writes_paused", "0"), MessageCreated);
        using var client = server.Client();

        var message = await AddMessage(client);

        Assert.Equal("22222222-2222-2222-2222-222222222222", message.Id);
        Assert.Equal(2, server.Count);
    }

    [Fact]
    public async Task ARefusedPutAfterAMergeIsSentAgainWithoutTheMerge()
    {
        var merged = new Reply(200,
            """{"status":"merged","sourceId":"e2","targetId":"e1","entity":{"id":"e1","name":"Alice","type":"PERSON"}}""");
        var paused = Refusal(503, "writes_paused", "0");
        using var server = new ReplyServer(merged, paused, paused, paused);
        using var client = server.Client();

        await Assert.ThrowsAsync<ServiceUnavailableException>(() =>
            client.LongTerm.MergeDuplicateEntitiesAsync("e2", "e1", "Alice Smith"));

        Assert.Equal(4, server.Count);
    }

    [Fact]
    public async Task GivesUpAfterTwoRetriesByDefault()
    {
        var busy = Refusal(409, "database_busy", "0");
        using var server = new ReplyServer(busy, busy, busy, MessageCreated);
        using var client = server.Client();

        await Assert.ThrowsAsync<ConflictException>(() => AddMessage(client));

        Assert.Equal(3, server.Count);
    }

    [Fact]
    public async Task FailsAtOnceWhenRetryAfterIsLongerThan120Seconds()
    {
        using var server = new ReplyServer(Refusal(503, "writes_paused", "121"), MessageCreated);
        using var client = server.Client();
        using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(2));

        var ex = await Assert.ThrowsAsync<ServiceUnavailableException>(() => AddMessage(client, deadline.Token));

        Assert.Equal(TimeSpan.FromSeconds(121), ex.RetryAfter);
        Assert.Equal(1, server.Count);
    }

    [Fact]
    public async Task SendsAPostAgainAfterA429RateLimitedWithRetryAfter()
    {
        using var server = new ReplyServer(Refusal(429, "rate_limited", "0"), MessageCreated);
        using var client = server.Client();

        await AddMessage(client);

        Assert.Equal(2, server.Count);
    }

    public static TheoryData<string, string, string?, string> NotSentAgain => new()
    {
        { "a listed code without Retry-After", "409 database_busy", null, "POST" },
        { "Retry-After on an unlisted code", "503 db_unreachable", "0", "POST" },
        { "a 429 with another code and Retry-After", "429 too_many_attempts", "0", "POST" },
        { "a 429 without Retry-After", "429 too_many_attempts", null, "POST" },
        { "Retry-After as an HTTP date", "503 writes_paused", "Wed, 21 Oct 2026 07:28:00 GMT", "POST" },
        { "a 502 on a GET", "502 bad_gateway", null, "GET" },
        { "a 503 with an unlisted code and Retry-After on a DELETE", "503 db_unreachable", "0", "DELETE" },
        { "a 502 on a POST", "502 bad_gateway", null, "POST" },
    };

    [Theory]
    [MemberData(nameof(NotSentAgain))]
    public async Task DoesNotSendAgainOutsideTheRule(string because, string refusal, string? retryAfter, string verb)
    {
        var parts = refusal.Split(' ');
        using var server = new ReplyServer(Refusal(int.Parse(parts[0]), parts[1], retryAfter), MessageCreated);
        using var client = server.Client();

        await Assert.ThrowsAnyAsync<TransportException>(() => Call(client, verb));

        Assert.True(server.Count == 1, $"{because}: {server.Count} requests, want 1");
    }

    private static Task Call(MemoryClient client, string verb, CancellationToken ct = default) => verb switch
    {
        "GET" => client.ShortTerm.ListConversationsAsync(ct: ct),
        "PUT" => client.LongTerm.UpdateEntityAsync("33333333-3333-3333-3333-333333333333", name: "Alice Smith", ct: ct),
        "DELETE" => client.ShortTerm.DeleteConversationAsync(Conversation, ct: ct),
        _ => AddMessage(client, ct),
    };

    [Fact]
    public async Task SendsAGetAgainAfterADroppedConnection()
    {
        using var server = new ReplyServer(new Reply(0) { Drop = true }, new Reply(200, """{"conversations":[]}"""));
        using var client = server.Client();
        var started = DateTime.UtcNow;

        var page = await client.ShortTerm.ListConversationsAsync();

        Assert.Empty(page.Conversations);
        Assert.True(DateTime.UtcNow - started >= TimeSpan.FromMilliseconds(450), "want a wait of 0.5s first");
    }

    [Theory]
    [InlineData("PUT", 200, """{"status":"updated","entity":{"id":"33333333-3333-3333-3333-333333333333","name":"Alice Smith","type":"person"}}""")]
    [InlineData("DELETE", 204, null)]
    public async Task SendsAPutOrDeleteAgainAfterADroppedConnection(string verb, int status, string? body)
    {
        using var server = new ReplyServer(new Reply(0) { Drop = true }, new Reply(status, body));
        using var client = server.Client();

        await Call(client, verb);

        Assert.True(server.Count >= 2, $"{server.Count} requests, want at least 2");
    }

    [Fact]
    public async Task DoesNotSendAPostAgainAfterADroppedConnection()
    {
        using var server = new ReplyServer(new Reply(0) { Drop = true }, MessageCreated);
        using var client = server.Client();

        await Assert.ThrowsAsync<ConnectionException>(() => AddMessage(client));

        Assert.Equal(1, server.Count);
    }

    [Fact]
    public async Task SendsAGetAgainAfterItTimesOut()
    {
        using var server = new ReplyServer(
            new Reply(200, """{"conversations":[]}""") { Delay = TimeSpan.FromSeconds(1) },
            new Reply(200, """{"conversations":[]}"""));
        using var client = server.Client(o => o.Timeout = TimeSpan.FromMilliseconds(100));

        Assert.Empty((await client.ShortTerm.ListConversationsAsync()).Conversations);
    }

    [Fact]
    public async Task ClearAllDataWaitsLongerThanTheClientTimeout()
    {
        using var server = new ReplyServer(
            new Reply(200, """{"status":"deleted","deleted":{}}""") { Delay = TimeSpan.FromMilliseconds(300) });
        using var client = server.Client(o =>
        {
            o.Timeout = TimeSpan.FromMilliseconds(100);
            o.MaxRetries = 0;
        });

        await client.ClearAllDataAsync();

        Assert.Equal(1, server.Count);
    }

    [Fact]
    public async Task SendsOnceWithMaxRetriesZero()
    {
        using var server = new ReplyServer(Refusal(503, "writes_paused", "0"), MessageCreated);
        using var client = server.Client(o => o.MaxRetries = 0);

        await Assert.ThrowsAsync<ServiceUnavailableException>(() => AddMessage(client));

        Assert.Equal(1, server.Count);
    }

    [Fact]
    public async Task FailsAtOnceWhenRetryAfterIsLongerThanMaxRetryWait()
    {
        using var server = new ReplyServer(Refusal(409, "database_busy", "6"), MessageCreated);
        using var client = server.Client(o => o.MaxRetryWait = TimeSpan.FromSeconds(5));
        using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(2));

        await Assert.ThrowsAsync<ConflictException>(() => AddMessage(client, deadline.Token));

        Assert.Equal(1, server.Count);
    }

    [Fact]
    public async Task CancellingTheTokenStopsTheWaitBeforeARetry()
    {
        using var server = new ReplyServer(Refusal(503, "writes_paused", "60"), MessageCreated);
        using var client = server.Client();
        using var cancel = new CancellationTokenSource(TimeSpan.FromMilliseconds(100));

        var call = AddMessage(client, cancel.Token);

        Assert.Same(call, await Task.WhenAny(call, Task.Delay(TimeSpan.FromSeconds(2))));
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => call);
        Assert.Equal(1, server.Count);
    }

    [Fact]
    public async Task CancellingTheTokenStopsARequestInFlightWithoutSendingItAgain()
    {
        using var server = new ReplyServer(new Reply(200, """{"conversations":[]}""") { Delay = TimeSpan.FromSeconds(1) });
        using var client = server.Client();
        using var cancel = new CancellationTokenSource(TimeSpan.FromMilliseconds(100));
        var started = DateTime.UtcNow;

        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => client.ShortTerm.ListConversationsAsync(ct: cancel.Token));

        Assert.True(DateTime.UtcNow - started < TimeSpan.FromMilliseconds(500), "want to return soon after the cancel");
        Assert.Equal(1, server.Count);
    }

    private sealed record Reply(int Status, string? Body = null)
    {
        public Dictionary<string, string> Headers { get; init; } = new();

        /// <summary>
        /// Closes the connection part way through the response. A connection
        /// closed before any response bytes is sent again by .NET itself for a
        /// request without a body, so the client would never see it.
        /// </summary>
        public bool Drop { get; init; }

        /// <summary>Holds the response back, until the client gives up at the latest.</summary>
        public TimeSpan Delay { get; init; }
    }

    /// <summary>
    /// Answers each request with the next reply on a loopback HttpListener and
    /// records the methods it saw. Every reply closes its connection, because
    /// .NET sends a bodiless request again by itself when a reused pooled
    /// connection turns out to be closed.
    /// </summary>
    private sealed class ReplyServer : IDisposable
    {
        private readonly HttpListener _listener = new();
        private readonly Queue<Reply> _replies;
        private readonly List<string> _methods = new();

        public string Url { get; }

        public ReplyServer(params Reply[] replies)
        {
            _replies = new Queue<Reply>(replies);
            var probe = new TcpListener(IPAddress.Loopback, 0);
            probe.Start();
            var port = ((IPEndPoint)probe.LocalEndpoint).Port;
            probe.Stop();
            Url = $"http://127.0.0.1:{port}";
            _listener.Prefixes.Add(Url + "/");
            _listener.Start();
            _ = Task.Run(Serve);
        }

        public int Count { get { lock (_methods) return _methods.Count; } }

        public MemoryClient Client(Action<MemoryClientOptions>? configure = null)
        {
            var options = new MemoryClientOptions { Endpoint = Url + "/v1", ApiKey = "nams_test_key" };
            configure?.Invoke(options);
            return new MemoryClient(options);
        }

        private async Task Serve()
        {
            while (_listener.IsListening)
            {
                HttpListenerContext context;
                try { context = await _listener.GetContextAsync(); }
                catch (Exception) { return; }
                _ = Task.Run(() => Answer(context));
            }
        }

        private async Task Answer(HttpListenerContext context)
        {
            Reply reply;
            lock (_methods)
            {
                _methods.Add(context.Request.HttpMethod);
                reply = _replies.Count > 0 ? _replies.Dequeue() : new Reply(500, """{"error":"no reply queued"}""");
            }
            var res = context.Response;
            try
            {
                if (reply.Delay > TimeSpan.Zero) await Task.Delay(reply.Delay);
                if (reply.Drop)
                {
                    res.ContentLength64 = 64;
                    await res.OutputStream.WriteAsync(Encoding.UTF8.GetBytes("""{"conversations":"""));
                    await res.OutputStream.FlushAsync();
                    res.Abort();
                    return;
                }
                res.KeepAlive = false;
                res.StatusCode = reply.Status;
                foreach (var (name, value) in reply.Headers) res.Headers[name] = value;
                if (reply.Body != null)
                {
                    var bytes = Encoding.UTF8.GetBytes(reply.Body);
                    res.ContentType = "application/json";
                    res.ContentLength64 = bytes.Length;
                    await res.OutputStream.WriteAsync(bytes);
                }
                res.Close();
            }
            catch (Exception)
            {
                // The client gave up on this request.
            }
        }

        public void Dispose()
        {
            _listener.Stop();
            _listener.Close();
        }
    }
}
