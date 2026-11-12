using Neo4j.Nams.Transport;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class CasingTests
{
    [Theory]
    [InlineData("", "")]
    [InlineData("id", "id")]
    [InlineData("user_id", "userId")]
    [InlineData("created_at", "createdAt")]
    [InlineData("source_stage", "sourceStage")]
    public void ToCamel_Conversions(string snake, string expected)
    {
        Assert.Equal(expected, Casing.ToCamel(snake));
    }

    [Theory]
    [InlineData("", "")]
    [InlineData("id", "id")]
    [InlineData("userId", "user_id")]
    [InlineData("createdAt", "created_at")]
    [InlineData("sourceStage", "source_stage")]
    public void ToSnake_Conversions(string camel, string expected)
    {
        Assert.Equal(expected, Casing.ToSnake(camel));
    }

    [Fact]
    public void SnakeToCamel_NestedDict()
    {
        var input = new Dictionary<string, object?>
        {
            ["user_id"] = "alice",
            ["source_ref"] = new Dictionary<string, object?> { ["is_active"] = true }
        };
        var result = (Dictionary<string, object?>)Casing.SnakeToCamel(input)!;

        Assert.Equal("alice", result["userId"]);
        var nested = (Dictionary<string, object?>)result["sourceRef"]!;
        Assert.Equal(true, nested["isActive"]);
    }

    [Fact]
    public void CamelToSnake_NestedDict()
    {
        var input = new Dictionary<string, object?>
        {
            ["userId"] = "alice",
            ["sourceRef"] = new Dictionary<string, object?> { ["isActive"] = true }
        };
        var result = (Dictionary<string, object?>)Casing.CamelToSnake(input)!;

        Assert.Equal("alice", result["user_id"]);
        var nested = (Dictionary<string, object?>)result["source_ref"]!;
        Assert.Equal(true, nested["is_active"]);
    }

    [Fact]
    public void Casing_IgnoresPrimitives()
    {
        Assert.Equal("hello", Casing.SnakeToCamel("hello"));
        Assert.Equal(42, Casing.SnakeToCamel(42));
        Assert.Null(Casing.SnakeToCamel(null));
    }

    [Fact]
    public void Casing_RoundTripIdempotent()
    {
        var original = new Dictionary<string, object?>
        {
            ["user_id"] = "alice",
            ["nested"] = new Dictionary<string, object?> { ["is_active"] = true }
        };
        var roundtrip = (Dictionary<string, object?>)Casing.CamelToSnake(Casing.SnakeToCamel(original))!;
        Assert.Equal("alice", roundtrip["user_id"]);
        var nested = (Dictionary<string, object?>)roundtrip["nested"]!;
        Assert.Equal(true, nested["is_active"]);
    }

    private static Dictionary<string, object?> Map(params (string Key, object? Value)[] entries) =>
        entries.ToDictionary(e => e.Key, e => e.Value);

    private static string Json(object? value) => System.Text.Json.JsonSerializer.Serialize(value);

    [Fact]
    public void MultiWordMetadataKey_IsSentAsWritten()
    {
        var metadata = Map(("source_app", "web"), ("traceId", "t-1"));
        Assert.Equal(
            Json(Map(("sessionId", "s"), ("metadata", metadata))),
            Json(Casing.SnakeToCamel(Map(("session_id", "s"), ("metadata", metadata)))));
    }

    [Fact]
    public void MultiWordMetadataKey_IsReadBackAsWritten()
    {
        var metadata = Map(("source_app", "web"), ("traceId", "t-1"));
        Assert.Equal(
            Json(Map(("conversation_id", "c"), ("metadata", metadata))),
            Json(Casing.CamelToSnake(Map(("conversationId", "c"), ("metadata", metadata)))));
    }

    [Fact]
    public void CypherParam_IsSentAsWritten()
    {
        var parameters = Map(("user_id", "alice"));
        Assert.Equal(
            Json(Map(("cypher", "RETURN $user_id"), ("params", parameters))),
            Json(Casing.SnakeToCamel(Map(("cypher", "RETURN $user_id"), ("params", parameters)))));
    }

    [Fact]
    public void QueryRowKeys_AreReadBackAsTheColumnsNameThem()
    {
        var columns = new List<object?> { "entityName" };
        var rows = new List<object?> { Map(("entityName", "Alice")) };
        Assert.Equal(
            Json(Map(("columns", columns), ("rows", rows), ("has_more", false))),
            Json(Casing.CamelToSnake(Map(("columns", columns), ("rows", rows), ("hasMore", false)))));
    }

    [Fact]
    public void NestedValueInsideMetadata_IsKeptAsWritten()
    {
        var metadata = Map(("source_app", "web"),
            ("nested", Map(("innerKey", 1), ("outer_key", new List<object?> { Map(("deepKey", 2)) }))));
        Assert.Equal(
            Json(Map(("messages", new List<object?> { Map(("messageId", "m"), ("metadata", metadata)) }))),
            Json(Casing.SnakeToCamel(Map(("messages", new List<object?> { Map(("message_id", "m"), ("metadata", metadata)) })))));
        Assert.Equal(
            Json(Map(("messages", new List<object?> { Map(("message_id", "m"), ("metadata", metadata)) }))),
            Json(Casing.CamelToSnake(Map(("messages", new List<object?> { Map(("messageId", "m"), ("metadata", metadata)) })))));
    }

    [Fact]
    public void EntityAndRelationshipProperties_AreKeptAsWritten()
    {
        var properties = Map(("home_city", "Zermatt"), ("visitCount", 2));
        Assert.Equal(
            Json(Map(("sourceId", "a"), ("properties", properties))),
            Json(Casing.SnakeToCamel(Map(("source_id", "a"), ("properties", properties)))));
        Assert.Equal(
            Json(Map(("source_id", "a"), ("properties", properties))),
            Json(Casing.CamelToSnake(Map(("sourceId", "a"), ("properties", properties)))));
    }

    [Fact]
    public void ToolCallArgumentsAndResultAndTraceMetrics_AreKeptAsWritten()
    {
        var args = Map(("max_results", 3));
        var result = new List<object?> { Map(("hitCount", 2)) };
        var metrics = Map(("latency_ms", 12));
        Assert.Equal(
            Json(Map(("toolName", "search"), ("arguments", args), ("result", result), ("metrics", metrics))),
            Json(Casing.SnakeToCamel(Map(("tool_name", "search"), ("arguments", args), ("result", result), ("metrics", metrics)))));
        Assert.Equal(
            Json(Map(("tool_name", "search"), ("arguments", args), ("result", result), ("metrics", metrics))),
            Json(Casing.CamelToSnake(Map(("toolName", "search"), ("arguments", args), ("result", result), ("metrics", metrics)))));
    }
}
