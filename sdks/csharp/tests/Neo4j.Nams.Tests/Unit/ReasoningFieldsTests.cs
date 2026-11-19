using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

/// <summary>
/// Trace metrics hold finite numbers only, and the TCK bridge protocol has no
/// step search, no trace-message link, and none of the trace, step and
/// tool-call fields that only NAMS takes: the bridge refuses each before any
/// request rather than drop it.
/// </summary>
[Trait("Category", "Unit")]
public class ReasoningFieldsTests
{
    // Nothing listens on the endpoint, so a request would fail with a ConnectionException instead.
    private static MemoryClient Client(TransportMode transport) => new(new MemoryClientOptions
    {
        Endpoint = transport == TransportMode.Bridge ? "http://127.0.0.1:9" : "http://127.0.0.1:9/v1",
        ApiKey = "nams_test",
        Transport = transport,
    });

    public static TheoryData<string, string> RestOnlyMethods => new()
    {
        { "SearchStepsAsync", "search_steps" },
        { "LinkTraceToMessageAsync", "link_trace_to_message" },
    };

    private static Task CallRestOnly(MemoryClient client, string method) => method switch
    {
        "SearchStepsAsync" => client.Reasoning.SearchStepsAsync("hotels"),
        "LinkTraceToMessageAsync" => client.Reasoning.LinkTraceToMessageAsync("t1", "m1"),
        _ => throw new ArgumentOutOfRangeException(nameof(method)),
    };

    [Theory]
    [MemberData(nameof(RestOnlyMethods))]
    public async Task RestOnlyMethod_IsNotSupportedOnTheBridge_BeforeAnyRequest(string method, string bridgeMethod)
    {
        using var client = Client(TransportMode.Bridge);

        var error = await Assert.ThrowsAsync<NotSupportedException>(() => CallRestOnly(client, method));
        Assert.Equal($"Method '{bridgeMethod}' is not supported by BridgeTransport: it is REST-only.", error.Message);
    }

    public static TheoryData<string, string, string> RestOnlyFields => new()
    {
        { "StartTraceAsync with metadata", "start_trace", "metadata" },
        { "StartTraceAsync with the message that started it", "start_trace", "triggered_by_message_id" },
        { "RecordStepAsync under a trace", "record_step", "trace_id" },
        { "RecordStepAsync with metadata", "record_step", "metadata" },
        { "RecordToolCallAsync with its message", "record_tool_call", "message_id" },
        { "RecordToolCallAsync with the entities it touched", "record_tool_call", "touched_entity_ids" },
        { "CompleteTraceAsync with an error kind", "complete_trace", "error_kind" },
        { "CompleteTraceAsync with metrics", "complete_trace", "metrics" },
        { "CompleteTraceAsync with related entities", "complete_trace", "related_entity_ids" },
        { "GetSimilarTracesAsync with a minimum score", "get_similar_traces", "min_score" },
        { "GetSimilarTracesAsync of one session", "get_similar_traces", "session_id" },
    };

    private static Task CallWithRestOnlyField(MemoryClient client, string call) => call switch
    {
        "StartTraceAsync with metadata" => client.Reasoning.StartTraceAsync("c1", "task", metadata: new() { ["channel"] = "web" }),
        "StartTraceAsync with the message that started it" => client.Reasoning.StartTraceAsync("c1", "task", triggeredByMessageId: "m1"),
        "RecordStepAsync under a trace" => client.Reasoning.RecordStepAsync("c1", "r", "a", traceId: "t1"),
        "RecordStepAsync with metadata" => client.Reasoning.RecordStepAsync("c1", "r", "a", metadata: new() { ["model"] = "m" }),
        "RecordToolCallAsync with its message" => client.Reasoning.RecordToolCallAsync("s1", "search", new(), messageId: "m1"),
        "RecordToolCallAsync with the entities it touched" =>
            client.Reasoning.RecordToolCallAsync("s1", "search", new(), touchedEntityIds: ["e1"]),
        "CompleteTraceAsync with an error kind" => client.Reasoning.CompleteTraceAsync("t1", errorKind: "timeout"),
        "CompleteTraceAsync with metrics" => client.Reasoning.CompleteTraceAsync("t1", metrics: new() { ["tokens"] = 1200 }),
        "CompleteTraceAsync with related entities" => client.Reasoning.CompleteTraceAsync("t1", relatedEntityIds: ["e1"]),
        "GetSimilarTracesAsync with a minimum score" => client.Reasoning.GetSimilarTracesAsync("task", minScore: 0.5),
        "GetSimilarTracesAsync of one session" => client.Reasoning.GetSimilarTracesAsync("task", sessionId: "c1"),
        _ => throw new ArgumentOutOfRangeException(nameof(call)),
    };

    [Theory]
    [MemberData(nameof(RestOnlyFields))]
    public async Task FieldTheBridgeProtocolLacks_IsNotSupportedOnTheBridge_BeforeAnyRequest(string call, string bridgeMethod, string param)
    {
        using var client = Client(TransportMode.Bridge);

        var error = await Assert.ThrowsAsync<NotSupportedException>(() => CallWithRestOnlyField(client, call));
        Assert.Equal($"Method '{bridgeMethod}' takes no '{param}' on BridgeTransport: it is REST-only.", error.Message);
    }

    public static TheoryData<double> NotFinite => new() { double.NaN, double.PositiveInfinity, double.NegativeInfinity };

    [Theory]
    [MemberData(nameof(NotFinite))]
    public async Task CompleteTraceAsync_RefusesAMetricThatJsonCannotCarry_BeforeAnyRequest(double value)
    {
        using var client = Client(TransportMode.Rest);

        var error = await Assert.ThrowsAsync<ValidationException>(() =>
            client.Reasoning.CompleteTraceAsync("t1", metrics: new() { ["latency_ms"] = 820.5, ["tokens"] = value }));
        Assert.Equal("CompleteTraceAsync: metric \"tokens\" must be a finite number", error.Message);
    }
}
