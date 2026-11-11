namespace Neo4j.Nams.Tests.E2E;

public sealed record E2ESettings(string Endpoint, string ApiKey)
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
        return (new E2ESettings(endpoint, apiKey), null);
    }
}
