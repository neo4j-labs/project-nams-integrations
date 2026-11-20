using Neo4j.Nams.Models;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.Query;

/// <summary>Read-only Cypher query console (hosted service only).</summary>
public class QueryConsole
{
    private readonly ITransport _transport;

    internal QueryConsole(ITransport transport) { _transport = transport; }

    /// <summary>
    /// Execute a read-only Cypher query. NAMS returns one page of up to 1000
    /// rows from <paramref name="offset"/> (default 0), and re-runs the
    /// statement for each page, so add <c>ORDER BY</c> for a stable order. Read
    /// the next page from <see cref="CypherResult.NextOffset"/> while
    /// <see cref="CypherResult.HasMore"/> is true. The offset is REST only: on
    /// the bridge it throws <see cref="Errors.NotSupportedException"/>, before
    /// any request.
    /// </summary>
    public async Task<CypherResult> CypherAsync(string cypher, Dictionary<string, object?>? parameters = null,
        int? offset = null, CancellationToken ct = default)
    {
        var request = new Dictionary<string, object?>
        {
            ["cypher"] = cypher,
            ["params"] = parameters ?? new Dictionary<string, object?>()
        };
        if (offset != null) request["offset"] = offset;
        var result = await _transport.RequestAsync<CypherResult>("cypher_query", request, ct);
        return result ?? new CypherResult();
    }
}
