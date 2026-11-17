using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Integration;

/// <summary>
/// User data crosses the REST transport with its keys as written, in both
/// directions: metadata, Cypher params and rows, and tool-call arguments and
/// result, which REST sends as their JSON text.
/// </summary>
[Trait("Category", "Integration")]
public class UserDataTests
{
    private const string MetadataJson =
        """{"source_app":"web","traceId":"t-1","nested":{"inner_key":{"deepKey":"v"}}}""";

    private static Dictionary<string, object?> Metadata() => new()
    {
        ["source_app"] = "web",
        ["traceId"] = "t-1",
        ["nested"] = new Dictionary<string, object?> { ["inner_key"] = new Dictionary<string, object?> { ["deepKey"] = "v" } },
    };

    [Fact]
    public async Task MessageMetadataIsSentAndReadBackAsWritten()
    {
        using var server = new OneReplyServer(201,
            $$"""{"id":"m1","conversationId":"c1","role":"user","content":"x","metadata":{{MetadataJson}}}""");
        using var client = server.Client();

        var message = await client.ShortTerm.AddMessageAsync("c1", MessageRole.User, "x", Metadata());

        AssertSameJson(MetadataJson, server.Sent!.Value.GetProperty("metadata"));
        AssertSameJson(MetadataJson, message.Metadata);
    }

    [Fact]
    public async Task ConversationMetadataIsSentAndReadBackAsWritten()
    {
        using var server = new OneReplyServer(201,
            $$"""{"id":"c1","userId":"alice","workspaceId":"ws","metadata":{{MetadataJson}}}""");
        using var client = server.Client();

        var conversation = await client.ShortTerm.CreateConversationAsync("alice", Metadata());

        AssertSameJson(MetadataJson, server.Sent!.Value.GetProperty("metadata"));
        AssertSameJson(MetadataJson, conversation.Metadata);
    }

    [Fact]
    public async Task CypherParamsAndRowsKeepTheirKeys()
    {
        using var server = new OneReplyServer(200,
            """{"columns":["entityName","entity_type"],"rows":[{"entityName":"Alice","entity_type":"PERSON"}],"stats":{}}""");
        using var client = server.Client();

        var result = await client.Query.CypherAsync("MATCH (e {userId: $user_id}) RETURN e.name AS entityName",
            new Dictionary<string, object?> { ["user_id"] = "alice", ["nested"] = new Dictionary<string, object?> { ["inner_key"] = 1 } });

        AssertSameJson("""{"user_id":"alice","nested":{"inner_key":1}}""", server.Sent!.Value.GetProperty("params"));
        Assert.Equal(new[] { "entityName", "entity_type" }, result.Columns);
        AssertSameJson("""[{"entityName":"Alice","entity_type":"PERSON"}]""", result.Rows);
    }

    [Fact]
    public async Task ToolCallArgumentsAndResultAreSentAsTheirJsonText()
    {
        using var server = new OneReplyServer(201,
            """{"id":"t1","stepId":"s1","toolName":"search","status":"success"}""");
        using var client = server.Client();

        await client.Reasoning.RecordToolCallAsync("s1", "search",
            new Dictionary<string, object?> { ["city_name"] = "Zermatt", ["maxResults"] = 3, ["filter"] = "stars>=4" },
            result: new Dictionary<string, object?> { ["hotel_count"] = 3 });

        Assert.Equal("""{"city_name":"Zermatt","maxResults":3,"filter":"stars>=4"}""",
            server.Sent!.Value.GetProperty("input").GetString());
        Assert.Equal("""{"hotel_count":3}""", server.Sent!.Value.GetProperty("output").GetString());
    }

    private static void AssertSameJson(string expected, object? actual) =>
        Assert.Equal(
            JsonSerializer.Serialize(JsonDocument.Parse(expected).RootElement),
            JsonSerializer.Serialize(actual));

    /// <summary>Answers every request with one reply and keeps the last request body.</summary>
    private sealed class OneReplyServer : IDisposable
    {
        private readonly HttpListener _listener = new();
        private readonly int _status;
        private readonly string _body;
        private readonly string _url;

        public JsonElement? Sent { get; private set; }

        public OneReplyServer(int status, string body)
        {
            _status = status;
            _body = body;
            var probe = new TcpListener(IPAddress.Loopback, 0);
            probe.Start();
            var port = ((IPEndPoint)probe.LocalEndpoint).Port;
            probe.Stop();
            _url = $"http://127.0.0.1:{port}";
            _listener.Prefixes.Add(_url + "/");
            _listener.Start();
            _ = Task.Run(Serve);
        }

        public MemoryClient Client() =>
            new(new MemoryClientOptions { Endpoint = _url + "/v1", ApiKey = "nams_test_key" });

        private async Task Serve()
        {
            while (_listener.IsListening)
            {
                HttpListenerContext context;
                try { context = await _listener.GetContextAsync(); }
                catch (Exception) { return; }
                using (var reader = new StreamReader(context.Request.InputStream))
                {
                    var text = await reader.ReadToEndAsync();
                    if (text.Length > 0) Sent = JsonDocument.Parse(text).RootElement.Clone();
                }
                var bytes = Encoding.UTF8.GetBytes(_body);
                context.Response.StatusCode = _status;
                context.Response.ContentType = "application/json";
                await context.Response.OutputStream.WriteAsync(bytes);
                context.Response.Close();
            }
        }

        public void Dispose() => _listener.Close();
    }
}
