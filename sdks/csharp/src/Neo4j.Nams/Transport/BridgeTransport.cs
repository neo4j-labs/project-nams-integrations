using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using Neo4j.Nams.Errors;

namespace Neo4j.Nams.Transport;

/// <summary>
/// BridgeTransport — speaks the TCK bridge protocol
/// (POST {endpoint}/{snake_case_method}, snake_case JSON).
/// Used by conformance servers and the local reference adapter.
/// </summary>
public class BridgeTransport : ITransport, IDisposable
{
    /// <summary>Methods of the hosted REST API that the TCK bridge protocol has no method for.</summary>
    private static readonly HashSet<string> RestOnly = new()
    {
        "list_api_keys", "create_api_key", "revoke_api_key", "rotate_api_key", "reveal_api_key",
        "refresh_access_token", "delete_user_memory", "get_extraction_status",
        "expand_graph", "bulk_add_entities", "bulk_add_relationships", "count_entities",
        "get_skill_capabilities", "generate_skill", "get_skill_run", "list_skills", "get_skill", "review_skill",
        "publish_skill", "delete_skill", "list_published_skills", "download_skill", "verify_skill",
        "explain_skill_provenance", "get_skill_drift", "get_skill_governance", "preview_skill_edit",
        "commit_skill_edit", "extract_skill_subprocedure",
        "list_ontologies", "get_ontology", "get_ontology_version", "get_active_ontology", "clone_ontology",
        "create_ontology", "update_ontology", "activate_ontology", "delete_ontology", "import_ontology",
        "diff_ontology", "migrate_ontology", "get_ontology_migration", "list_pending_types", "map_pending_type",
        "search_steps", "link_trace_to_message",
        "create_workspace", "list_workspaces", "get_workspace", "rename_workspace", "delete_workspace",
        "provision_workspace", "reprovision_workspace", "list_workspace_archives", "list_workspace_members",
        "invite_workspace_member", "remove_workspace_member", "list_workspace_invitations",
        "revoke_workspace_invitation", "list_my_invitations", "accept_invitation", "decline_invitation",
        "leave_workspace", "get_workspace_database", "switch_workspace_database",
        "test_workspace_database_connection", "reveal_workspace_database_credentials", "get_resolution_config",
        "set_resolution_config", "get_relations_config", "set_relations_config",
        "list_reviews", "get_review_stats", "decide_review", "reopen_review",
    };

    /// <summary>Params that only NAMS takes: the TCK bridge protocol has no field for them in these methods.</summary>
    private static readonly Dictionary<string, string[]> RestOnlyParams = new()
    {
        ["list_conversations"] = ["cursor"],
        ["delete_conversation"] = ["purge"],
        ["add_entity"] = ["properties"],
        ["search_entities"] = ["type"],
        ["get_entity_by_name"] = ["type"],
        ["get_related_entities"] = ["limit"],
        ["list_entities"] = ["sort", "order", "cursor", "from", "to"],
        ["get_entity_graph"] = ["limit", "type", "from", "to"],
        ["add_relationship"] = ["confidence"],
        ["start_trace"] = ["metadata", "triggered_by_message_id"],
        ["record_step"] = ["trace_id", "metadata"],
        ["record_tool_call"] = ["message_id", "touched_entity_ids"],
        ["complete_trace"] = ["error_kind", "metrics", "related_entity_ids"],
        ["list_traces"] = ["offset"],
        ["get_similar_traces"] = ["min_score", "session_id"],
        ["cypher_query"] = ["offset"],
    };

    /// <summary>The only bridge method that the TCK bridge protocol gives a user.</summary>
    private const string TakesUser = "create_conversation";

    private readonly string _endpoint;
    private readonly HttpClient _httpClient;
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNamingPolicy = null,
        DefaultIgnoreCondition = System.Text.Json.Serialization.JsonIgnoreCondition.WhenWritingNull
    };

    public BridgeTransport(string endpoint, string? apiKey = null, TimeSpan? timeout = null,
        IDictionary<string, string>? headers = null)
    {
        _endpoint = endpoint.TrimEnd('/');
        _httpClient = new HttpClient { Timeout = timeout ?? TimeSpan.FromSeconds(30) };

        if (!string.IsNullOrEmpty(apiKey))
        {
            _httpClient.DefaultRequestHeaders.Authorization =
                new AuthenticationHeaderValue("Bearer", apiKey);
        }
        if (headers != null)
        {
            foreach (var kv in headers)
                _httpClient.DefaultRequestHeaders.TryAddWithoutValidation(kv.Key, kv.Value);
        }
    }

    public async Task<T?> RequestAsync<T>(string method, Dictionary<string, object?>? parameters = null, CancellationToken ct = default)
    {
        var response = await SendAsync(method, parameters, ct);
        if (response.StatusCode == System.Net.HttpStatusCode.NoContent) return default;
        var json = await response.Content.ReadAsStringAsync(ct);
        if (string.IsNullOrEmpty(json) || json == "null") return default;
        return JsonSerializer.Deserialize<T>(json, JsonOptions);
    }

    public async Task RequestAsync(string method, Dictionary<string, object?>? parameters = null, CancellationToken ct = default)
    {
        await SendAsync(method, parameters, ct);
    }

    public async Task ConnectAsync(CancellationToken ct = default)
    {
        try { await RequestAsync<object>("setup", null, ct); }
        catch (HttpRequestException ex) { throw new ConnectionException($"Failed to connect to {_endpoint}", ex); }
    }

    public Task CloseAsync(CancellationToken ct = default) => Task.CompletedTask;

    private async Task<HttpResponseMessage> SendAsync(string method, Dictionary<string, object?>? parameters, CancellationToken ct)
    {
        if (RestOnly.Contains(method))
            throw new NotSupportedException($"Method '{method}' is not supported by BridgeTransport: it is REST-only.");
        if (method != TakesUser && parameters != null && parameters.TryGetValue("user_id", out var user) && user != null)
            throw new NotSupportedException($"Method '{method}' takes no user on BridgeTransport: a user is REST-only.");
        var restOnlyParam = RestOnlyParams.GetValueOrDefault(method, [])
            .FirstOrDefault(param => parameters != null && parameters.TryGetValue(param, out var value) && value != null);
        if (restOnlyParam != null)
            throw new NotSupportedException($"Method '{method}' takes no '{restOnlyParam}' on BridgeTransport: it is REST-only.");
        var url = $"{_endpoint}/{method}";

        Dictionary<string, object?>? cleanParams = null;
        if (parameters != null)
        {
            cleanParams = new Dictionary<string, object?>();
            foreach (var kvp in parameters)
                if (kvp.Value != null) cleanParams[kvp.Key] = kvp.Value;
        }

        var bodyJson = cleanParams != null ? JsonSerializer.Serialize(cleanParams, JsonOptions) : "{}";
        var content = new StringContent(bodyJson, Encoding.UTF8, "application/json");

        HttpResponseMessage response;
        try { response = await _httpClient.PostAsync(url, content, ct); }
        catch (TaskCanceledException ex) when (!ct.IsCancellationRequested)
        { throw new ConnectionException($"Request to {url} timed out", ex); }
        catch (HttpRequestException ex)
        { throw new ConnectionException($"Failed to connect to {url}", ex); }

        if (response.IsSuccessStatusCode || response.StatusCode == System.Net.HttpStatusCode.NoContent)
            return response;

        var errorBody = await response.Content.ReadAsStringAsync(ct);
        var statusCode = (int)response.StatusCode;

        if (statusCode == 401 || statusCode == 403)
            throw new AuthenticationException($"Authentication failed: {errorBody}");
        if (statusCode == 404)
            throw new NotFoundException($"Not found: {errorBody}");

        throw new TransportException($"HTTP {statusCode}: {errorBody}", statusCode, errorBody);
    }

    public void Dispose()
    {
        _httpClient.Dispose();
        GC.SuppressFinalize(this);
    }
}

/// <summary>v0.1 alias for BridgeTransport. Kept for backwards compatibility.</summary>
[Obsolete("Use BridgeTransport. HttpTransport is kept for v0.1 compatibility.")]
public class HttpTransport : BridgeTransport
{
    public HttpTransport(string endpoint, string? apiKey = null, TimeSpan? timeout = null)
        : base(endpoint, apiKey, timeout) { }
}
