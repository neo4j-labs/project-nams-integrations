using System.Text.Json.Serialization;
using Neo4j.Nams.Auth;
using Neo4j.Nams.Ontologies;
using Neo4j.Nams.LongTerm;
using Neo4j.Nams.Models;
using Neo4j.Nams.Query;
using Neo4j.Nams.Reasoning;
using Neo4j.Nams.Reviews;
using Neo4j.Nams.ShortTerm;
using Neo4j.Nams.Skills;
using Neo4j.Nams.Transport;
using Neo4j.Nams.Workspaces;

namespace Neo4j.Nams;

/// <summary>
/// Client for neo4j-agent-memory. Picks the transport automatically:
///
///   • REST when the endpoint contains a /v1 segment (hosted service).
///   • Bridge otherwise (TCK conformance servers, local reference).
///
/// Override the choice with <see cref="MemoryClientOptions.Transport"/>.
/// </summary>
public class MemoryClient : IAsyncDisposable, IDisposable
{
    private readonly ITransport _transport;
    private readonly bool _ownsTransport;

    public ShortTermMemory ShortTerm { get; }
    public LongTermMemory LongTerm { get; }
    public ReasoningMemory Reasoning { get; }
    public QueryConsole Query { get; }
    public AuthClient Auth { get; }
    public OntologyClient Ontology { get; }
    public ReviewsClient Reviews { get; }
    public SkillsClient Skills { get; }
    public WorkspaceClient Workspace { get; }

    public MemoryClient(MemoryClientOptions options)
    {
        _transport = BuildTransport(options);
        _ownsTransport = true;
        ShortTerm = new ShortTermMemory(_transport);
        LongTerm = new LongTermMemory(_transport);
        Reasoning = new ReasoningMemory(_transport);
        Query = new QueryConsole(_transport);
        Auth = new AuthClient(_transport);
        Ontology = new OntologyClient(_transport);
        Reviews = new ReviewsClient(_transport);
        Skills = new SkillsClient(_transport);
        Workspace = new WorkspaceClient(_transport);
    }

    public MemoryClient(ITransport transport)
    {
        _transport = transport;
        _ownsTransport = false;
        ShortTerm = new ShortTermMemory(_transport);
        LongTerm = new LongTermMemory(_transport);
        Reasoning = new ReasoningMemory(_transport);
        Query = new QueryConsole(_transport);
        Auth = new AuthClient(_transport);
        Ontology = new OntologyClient(_transport);
        Reviews = new ReviewsClient(_transport);
        Skills = new SkillsClient(_transport);
        Workspace = new WorkspaceClient(_transport);
    }

    private static ITransport BuildTransport(MemoryClientOptions options)
    {
        var mode = options.Transport;
        if (mode == TransportMode.Auto)
            mode = LooksLikeRest(options.Endpoint) ? TransportMode.Rest : TransportMode.Bridge;

        return mode switch
        {
            TransportMode.Rest => new RestTransport(options.Endpoint, options.ApiKey, options.Timeout, options.TokenProvider, options.Headers,
                options.MaxRetries, options.MaxRetryWait,
                options.WorkspaceId ?? Environment.GetEnvironmentVariable("MEMORY_WORKSPACE_ID")),
            _ => new BridgeTransport(options.Endpoint, options.ApiKey, options.Timeout, options.Headers),
        };
    }

    private static bool LooksLikeRest(string endpoint)
    {
        if (string.IsNullOrEmpty(endpoint)) return false;
        foreach (var segment in endpoint.Split('/'))
        {
            if (segment.Length >= 2 && segment[0] == 'v' &&
                int.TryParse(segment.AsSpan(1), out _))
                return true;
        }
        return false;
    }

    public Task ConnectAsync(CancellationToken ct = default) => _transport.ConnectAsync(ct);
    public Task CloseAsync(CancellationToken ct = default) => _transport.CloseAsync(ct);

    /// <summary>
    /// Deletes all memory of the whole workspace, for every user: conversations
    /// and their messages, reasoning traces, steps and tool calls, entities with
    /// their aliases, relationships and feedback, and skills. The ontology,
    /// settings, members and API keys stay. NAMS requires the
    /// <c>memory:write</c> and <c>entities:write</c> scopes.
    /// </summary>
    /// <remarks>
    /// NAMS deletes in batches and answers <c>incomplete</c> when it runs out of
    /// time, so the call is sent again until NAMS answers <c>deleted</c>. Each
    /// round can take up to about a minute, so on REST its request times out
    /// after 60 seconds, or after <see cref="MemoryClientOptions.Timeout"/> when
    /// that is longer.
    /// </remarks>
    public async Task ClearAllDataAsync(CancellationToken ct = default)
    {
        ClearAllDataReply? reply;
        do
        {
            reply = await _transport.RequestAsync<ClearAllDataReply>("clear_all_data", null, ct);
        } while (reply?.Status == "incomplete");
    }

    private sealed record ClearAllDataReply([property: JsonPropertyName("status")] string? Status);

    /// <summary>
    /// Delete everything stored for one user: the conversations created with
    /// <paramref name="userId"/>, with everything they own, and the entities in
    /// that user's memory, with their aliases and relationships. Shared entities
    /// and other users' memory stay. NAMS requires the <c>memory:write</c> and
    /// <c>entities:write</c> scopes. REST only: on the bridge it throws
    /// <see cref="NotSupportedException"/>, and a blank user throws
    /// <see cref="Errors.ValidationException"/>, before any request.
    /// </summary>
    /// <remarks>
    /// NAMS deletes in batches and answers <c>incomplete</c> when it runs out of
    /// time, so the call is sent again until NAMS answers <c>deleted</c>, and the
    /// result counts what every call deleted. Each round can take up to about a
    /// minute, so its request times out after 60 seconds, or after
    /// <see cref="MemoryClientOptions.Timeout"/> when that is longer.
    /// </remarks>
    public async Task<UserMemoryDeletion> DeleteUserMemoryAsync(string userId, CancellationToken ct = default)
    {
        var parameters = new Dictionary<string, object?> { ["user_id"] = User.Param("DeleteUserMemoryAsync", userId) };
        var total = new UserMemoryDeletion { UserId = userId };
        DeleteUserMemoryReply? reply;
        do
        {
            reply = await _transport.RequestAsync<DeleteUserMemoryReply>("delete_user_memory", parameters, ct);
            if (!string.IsNullOrEmpty(reply?.UserId)) total.UserId = reply.UserId;
            total.Deleted.Add(reply?.Deleted);
        } while (reply?.Status == "incomplete");
        return total;
    }

    private sealed record DeleteUserMemoryReply(
        [property: JsonPropertyName("user_id")] string? UserId,
        [property: JsonPropertyName("status")] string? Status,
        [property: JsonPropertyName("deleted")] UserMemoryCounts? Deleted);

    public async ValueTask DisposeAsync()
    {
        await CloseAsync();
        if (_ownsTransport && _transport is IDisposable d) d.Dispose();
        GC.SuppressFinalize(this);
    }

    public void Dispose()
    {
        if (_ownsTransport && _transport is IDisposable d) d.Dispose();
        GC.SuppressFinalize(this);
    }
}
