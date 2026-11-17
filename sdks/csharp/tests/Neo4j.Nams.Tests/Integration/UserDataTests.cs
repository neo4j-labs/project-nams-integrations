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
    private const string MetadataJson = """{"source_app":"web","traceId":"t-1"}""";

    private static Dictionary<string, string> Metadata() => new()
    {
        ["source_app"] = "web",
        ["traceId"] = "t-1",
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
}
