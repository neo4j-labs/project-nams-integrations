namespace Neo4j.Nams.Tests.E2E;

/// <summary>
/// What the e2e suite reads from the environment. There is no default
/// endpoint, so a run never sends e2e traffic to production by accident:
/// without MEMORY_ENDPOINT or MEMORY_API_KEY the suite skips, and the reason
/// says which one is missing. CI sets MEMORY_ENDPOINT to the NAMS dev API and
/// MEMORY_E2E_USER_ID to a prefix unique to the run.
/// </summary>
public sealed record E2ESettings(string Endpoint, string ApiKey, string UserIdPrefix)
{
    public static (E2ESettings? Settings, string? SkipReason) Read(Func<string, string?> getenv)
    {
        var apiKey = getenv("MEMORY_API_KEY")?.Trim() ?? "";
        var endpoint = getenv("MEMORY_ENDPOINT")?.Trim() ?? "";
        var missing = new List<string>();
        if (apiKey.Length == 0) missing.Add("MEMORY_API_KEY");
        if (endpoint.Length == 0) missing.Add("MEMORY_ENDPOINT");
        if (missing.Count > 0)
        {
            var verb = missing.Count > 1 ? "are" : "is";
            return (null, $"{string.Join(" and ", missing)} {verb} not set");
        }
        var prefix = getenv("MEMORY_E2E_USER_ID")?.Trim();
        return (new E2ESettings(endpoint, apiKey, string.IsNullOrEmpty(prefix) ? "tck-e2e-cs" : prefix), null);
    }
}
