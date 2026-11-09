using Neo4j.Nams.Models;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.Query;

/// <summary>Read-only Cypher query console (hosted service only).</summary>
public class QueryConsole
{
    private readonly ITransport _transport;

    internal QueryConsole(ITransport transport) { _transport = transport; }

    /// <summary>Execute a read-only Cypher query.</summary>
    public async Task<CypherResult> CypherAsync(string cypher, Dictionary<string, object?>? parameters = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<CypherResult>("cypher_query", new()
        {
            ["cypher"] = cypher,
            ["params"] = parameters ?? new Dictionary<string, object?>()
        }, ct);
        return result ?? new CypherResult();
    }
}
