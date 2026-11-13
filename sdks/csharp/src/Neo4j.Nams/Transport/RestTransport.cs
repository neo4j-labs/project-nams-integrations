using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using System.Web;
using Neo4j.Nams.Errors;

namespace Neo4j.Nams.Transport;

/// <summary>
/// Token provider — returns a fresh bearer token. Used for OAuth refresh flows.
/// </summary>
public delegate Task<string> TokenProvider(CancellationToken ct);

/// <summary>
/// RestTransport — speaks the hosted Neo4j Agent Memory REST API at
/// <c>https://memory.neo4jlabs.com/v1</c>.
///
/// Maps bridge-style <c>RequestAsync(method, params)</c> calls to REST endpoints
/// with snake_case ↔ camelCase translation. Bridge methods that have no REST
/// equivalent throw <see cref="NotSupportedException"/>.
/// </summary>
public class RestTransport : ITransport, IDisposable
{
    private readonly string _endpoint;
    private readonly string? _apiKey;
    private readonly TokenProvider? _tokenProvider;
    private readonly HttpClient _httpClient;
    private readonly int _maxRetries;
    private readonly TimeSpan _maxRetryWait;

    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        DefaultIgnoreCondition = System.Text.Json.Serialization.JsonIgnoreCondition.WhenWritingNull
    };

    public RestTransport(string endpoint, string? apiKey = null, TimeSpan? timeout = null,
        TokenProvider? tokenProvider = null, IDictionary<string, string>? headers = null,
        int maxRetries = DefaultMaxRetries, TimeSpan? maxRetryWait = null)
    {
        _endpoint = endpoint.TrimEnd('/');
        _maxRetries = maxRetries;
        _maxRetryWait = maxRetryWait ?? DefaultMaxRetryWait;
        _apiKey = apiKey;
        _tokenProvider = tokenProvider;
        _httpClient = new HttpClient { Timeout = timeout ?? TimeSpan.FromSeconds(30) };
        if (headers != null)
        {
            foreach (var kv in headers)
                _httpClient.DefaultRequestHeaders.TryAddWithoutValidation(kv.Key, kv.Value);
        }
    }

    private record Route(string HttpMethod, string Path, string[]? PathParams = null,
        string[]? QueryParams = null, bool HasBody = false,
        Func<object?, IDictionary<string, object?>, object?>? Shape = null);

    private static readonly Route Noop = new("NOOP", "");
    private static readonly Route Unsupported = new("UNSUPPORTED", "");

    private static readonly Dictionary<string, Route> Routes = new()
    {
        // Lifecycle
        ["setup"] = Noop,
        ["teardown"] = Noop,
        ["clear_all_data"] = Noop,

        // Short-Term legacy (mapped where possible)
        ["add_message"] = new("POST", "/conversations/{sessionId}/messages",
            PathParams: new[] { "sessionId" }, HasBody: true),
        ["get_conversation"] = new("GET", "/conversations/{sessionId}/messages",
            PathParams: new[] { "sessionId" }, QueryParams: new[] { "limit" },
            Shape: (raw, p) =>
            {
                object? messages = raw;
                if (raw is IDictionary<string, object?> m && m.TryGetValue("messages", out var msgs)) messages = msgs;
                // The service lists newest first; the bridge contract is insertion order.
                if (messages is List<object?> list) messages = Enumerable.Reverse(list).ToList();
                return new Dictionary<string, object?>
                {
                    ["id"] = p["sessionId"],
                    ["session_id"] = p["sessionId"],
                    ["messages"] = messages,
                };
            }),
        ["list_sessions"] = new("GET", "/conversations", QueryParams: new[] { "limit" },
            Shape: (raw, _) =>
            {
                var list = new List<object?>();
                if (raw is IDictionary<string, object?> m && m.TryGetValue("conversations", out var conv) && conv is List<object?> arr)
                {
                    foreach (var item in arr)
                    {
                        if (item is IDictionary<string, object?> c)
                        {
                            list.Add(new Dictionary<string, object?>
                            {
                                ["session_id"] = (c.TryGetValue("id", out var __id) ? __id : null),
                                ["message_count"] = (c.TryGetValue("messageCount", out var __mc) ? __mc : 0) ?? 0,
                                ["created_at"] = (c.TryGetValue("createdAt", out var __ca) ? __ca : null),
                                ["updated_at"] = (c.TryGetValue("updatedAt", out var __ua) ? __ua : null),
                            });
                        }
                    }
                }
                return list;
            }),
        ["search_messages"] = new("POST", "/conversations/{sessionId}/search",
            PathParams: new[] { "sessionId" }, HasBody: true,
            Shape: (raw, _) => raw is IDictionary<string, object?> m && m.TryGetValue("messages", out var msgs) ? msgs : raw),
        ["clear_session"] = new("DELETE", "/conversations/{sessionId}", PathParams: new[] { "sessionId" }),
        ["delete_message"] = Unsupported,

        // Long-Term legacy
        ["add_entity"] = new("POST", "/entities", HasBody: true),
        ["search_entities"] = new("POST", "/entities/search", HasBody: true,
            Shape: (raw, _) => raw is IDictionary<string, object?> m && m.TryGetValue("entities", out var e) ? e : raw),
        ["add_preference"] = Unsupported,
        ["add_fact"] = Unsupported,
        ["search_preferences"] = Unsupported,
        ["get_entity_by_name"] = Unsupported,
        ["get_related_entities"] = Unsupported,
        ["add_relationship"] = Unsupported,
        ["merge_duplicate_entities"] = Unsupported,
        ["start_trace"] = Unsupported,
        ["add_step"] = Unsupported,
        ["record_tool_call"] = new("POST", "/reasoning/tool-calls", HasBody: true),
        ["complete_trace"] = Unsupported,
        ["get_trace_with_steps"] = Unsupported,
        ["list_traces"] = Unsupported,
        ["get_tool_stats"] = Unsupported,
        ["get_similar_traces"] = Unsupported,

        // Volume 5 / hosted-native
        ["create_conversation"] = new("POST", "/conversations", HasBody: true),
        ["list_conversations"] = new("GET", "/conversations", QueryParams: new[] { "limit" },
            Shape: (raw, _) => raw is IDictionary<string, object?> m && m.TryGetValue("conversations", out var c) ? c : raw),
        ["get_conversation_metadata"] = new("GET", "/conversations/{conversationId}", PathParams: new[] { "conversationId" }),
        ["delete_conversation"] = new("DELETE", "/conversations/{conversationId}", PathParams: new[] { "conversationId" }),
        ["get_context"] = new("GET", "/conversations/{conversationId}/context", PathParams: new[] { "conversationId" }),
        ["bulk_add_messages"] = new("POST", "/conversations/{conversationId}/messages/bulk",
            PathParams: new[] { "conversationId" }, HasBody: true,
            Shape: (raw, _) => raw is IDictionary<string, object?> m && m.TryGetValue("messages", out var x) ? x : raw),
        ["get_observations"] = new("GET", "/conversations/{conversationId}/observations",
            PathParams: new[] { "conversationId" }, QueryParams: new[] { "limit" },
            Shape: (raw, _) => raw is IDictionary<string, object?> m && m.TryGetValue("observations", out var x) ? x : raw),
        ["get_reflections"] = new("GET", "/conversations/{conversationId}/reflections",
            PathParams: new[] { "conversationId" },
            Shape: (raw, _) => raw is IDictionary<string, object?> m && m.TryGetValue("reflections", out var x) ? x : raw),
        ["list_entities"] = new("GET", "/entities", QueryParams: new[] { "type", "limit" },
            Shape: (raw, _) => raw is IDictionary<string, object?> m && m.TryGetValue("entities", out var x) ? x : raw),
        ["get_entity"] = new("GET", "/entities/{entityId}", PathParams: new[] { "entityId" }),
        ["update_entity"] = new("PUT", "/entities/{entityId}", PathParams: new[] { "entityId" }, HasBody: true),
        ["delete_entity"] = new("DELETE", "/entities/{entityId}", PathParams: new[] { "entityId" }),
        ["set_entity_feedback"] = new("PUT", "/entities/{entityId}/feedback", PathParams: new[] { "entityId" }, HasBody: true),
        ["get_entity_history"] = new("GET", "/entities/{entityId}/history", PathParams: new[] { "entityId" }),
        ["merge_entities"] = new("POST", "/entities/{sourceId}/merge", PathParams: new[] { "sourceId" }, HasBody: true),
        ["get_entity_graph"] = new("GET", "/entities/graph"),
        ["explain_step"] = new("GET", "/reasoning/explain/{stepId}", PathParams: new[] { "stepId" }),
        ["get_trace_by_conversation"] = new("GET", "/reasoning/trace/{conversationId}", PathParams: new[] { "conversationId" }),
        ["get_entity_provenance"] = new("GET", "/reasoning/provenance/{entityId}", PathParams: new[] { "entityId" }),
        ["record_step"] = new("POST", "/reasoning/steps", HasBody: true),
        ["list_steps"] = new("GET", "/reasoning/steps", QueryParams: new[] { "conversation_id" },
            Shape: (raw, _) => raw is IDictionary<string, object?> m && m.TryGetValue("steps", out var s) ? s : raw),
        ["cypher_query"] = new("POST", "/query", HasBody: true),

        // Auth
        ["list_api_keys"] = new("GET", "/auth/api-keys", QueryParams: new[] { "workspace_id" },
            Shape: (raw, _) =>
            {
                if (raw is IDictionary<string, object?> m)
                {
                    if (m.TryGetValue("keys", out var k)) return k;
                    if (m.TryGetValue("api_keys", out var ak)) return ak;
                }
                return raw;
            }),
        ["create_api_key"] = new("POST", "/auth/api-keys", HasBody: true),
        ["revoke_api_key"] = new("DELETE", "/auth/api-keys/{keyId}", PathParams: new[] { "keyId" }),
        ["reveal_api_key"] = new("GET", "/auth/api-keys/{keyId}/reveal",
            PathParams: new[] { "keyId" }, QueryParams: new[] { "workspace_id" }),
        ["refresh_access_token"] = new("POST", "/auth/refresh", HasBody: true),
    };

    public async Task<T?> RequestAsync<T>(string method, Dictionary<string, object?>? parameters = null, CancellationToken ct = default)
    {
        var (success, raw) = await ExecuteAsync(method, parameters, ct);
        if (!success) return default;
        if (raw == null) return default;

        // Re-marshal to typed result.
        var snake = Casing.CamelToSnake(raw);
        var json = JsonSerializer.Serialize(snake, JsonOptions);
        return JsonSerializer.Deserialize<T>(json, JsonOptions);
    }

    public async Task RequestAsync(string method, Dictionary<string, object?>? parameters = null, CancellationToken ct = default)
    {
        await ExecuteAsync(method, parameters, ct);
    }

    public async Task ConnectAsync(CancellationToken ct = default)
    {
        var req = new HttpRequestMessage(HttpMethod.Get, $"{_endpoint}/conversations?limit=1");
        await ApplyHeadersAsync(req, hasBody: false, ct);
        try
        {
            using var resp = await _httpClient.SendAsync(req, ct);
            if (resp.StatusCode is System.Net.HttpStatusCode.Unauthorized or System.Net.HttpStatusCode.Forbidden)
            {
                var status = (int)resp.StatusCode;
                throw AuthFailure(status, await resp.Content.ReadAsStringAsync(ct), $"Authentication failed: {status}");
            }
        }
        catch (HttpRequestException ex)
        {
            throw new ConnectionException($"Failed to connect to {_endpoint}", ex);
        }
    }

    public Task CloseAsync(CancellationToken ct = default) => Task.CompletedTask;

    private async Task<(bool, object?)> ExecuteAsync(string method, Dictionary<string, object?>? parameters, CancellationToken ct)
    {
        if (!Routes.TryGetValue(method, out var route))
            throw new NotSupportedException($"Method '{method}' is not supported by RestTransport.");
        if (ReferenceEquals(route, Noop)) return (true, null);
        if (ReferenceEquals(route, Unsupported))
            throw new NotSupportedException($"Method '{method}' has no equivalent in the hosted REST API.");

        var camelParams = (Dictionary<string, object?>)(Casing.SnakeToCamel(parameters ?? new()) ?? new Dictionary<string, object?>());
        var consumed = new HashSet<string>();

        // Path
        var path = route.Path;
        if (route.PathParams != null)
        {
            foreach (var p in route.PathParams)
            {
                if (!camelParams.TryGetValue(p, out var v) || v == null || (v is string s && s.Length == 0))
                    throw new TransportException($"Missing path param '{p}' for method '{method}'", 400, null);
                path = path.Replace("{" + p + "}", Uri.EscapeDataString(v.ToString()!));
                consumed.Add(p);
            }
        }

        // Query — the hosted REST API uses snake_case for query params
        // (conversation_id, workspace_id, etc.). Look up the value from the
        // ORIGINAL snake-cased params; fall back to the camelCase form if
        // the caller already supplied it that way. Mark both forms as
        // consumed so neither leaks into the body.
        var qs = "";
        var originalParams = parameters ?? new Dictionary<string, object?>();
        if (route.QueryParams != null)
        {
            var pairs = new List<string>();
            foreach (var qp in route.QueryParams)
            {
                object? v = null;
                if (originalParams.TryGetValue(qp, out var got) && got != null)
                {
                    v = got;
                }
                else
                {
                    var camelName = Casing.ToCamel(qp);
                    if (camelParams.TryGetValue(camelName, out var camelGot) && camelGot != null)
                    {
                        v = camelGot;
                    }
                }
                if (v != null)
                {
                    pairs.Add($"{qp}={HttpUtility.UrlEncode(v.ToString())}");
                    consumed.Add(qp);
                    consumed.Add(Casing.ToCamel(qp));
                }
            }
            if (pairs.Count > 0) qs = "?" + string.Join("&", pairs);
        }

        // Body
        string? bodyJson = null;
        if (route.HasBody)
        {
            var body = new Dictionary<string, object?>();
            foreach (var kv in camelParams)
                if (!consumed.Contains(kv.Key) && kv.Value != null)
                    body[kv.Key] = kv.Value;
            bodyJson = JsonSerializer.Serialize(body, JsonOptions);
        }

        var url = $"{_endpoint}{path}{qs}";
        for (var retries = 0; ; retries++)
        {
            try
            {
                return await AttemptAsync(method, route, url, bodyJson, camelParams, ct);
            }
            catch (MemoryException ex) when (RetryWait(ex, route.HttpMethod, retries) is { } wait)
            {
                await Task.Delay(wait, ct);
            }
        }
    }

    internal const int DefaultMaxRetries = 2;
    internal static readonly TimeSpan DefaultMaxRetryWait = TimeSpan.FromSeconds(120);

    // Codes NAMS refuses with before it acts, by status, so a request refused
    // with one and a Retry-After is safe to send again.
    private static readonly Dictionary<int, string[]> Refusals = new()
    {
        [409] = new[] { "database_busy" },
        [429] = new[] { "rate_limited" },
        [503] = new[] { "writes_paused", "user_partition_not_ready" },
    };

    /// <summary>
    /// How long to wait before sending again after <paramref name="ex"/>, or
    /// null to give up. A refusal waits its Retry-After. A timeout or a
    /// dropped connection may have reached NAMS, so only a GET, PUT or DELETE
    /// is sent again, after 0.5s and then 1s.
    /// </summary>
    private TimeSpan? RetryWait(MemoryException ex, string httpMethod, int retries)
    {
        if (retries >= _maxRetries) return null;
        if (ex is ConnectionException)
            return httpMethod != "POST" ? TimeSpan.FromMilliseconds(500 << retries) : null;
        if (ex is TransportException { RetryAfter: { } retryAfter, StatusCode: { } status, Code: { } code }
            && Refusals.TryGetValue(status, out var codes) && codes.Contains(code)
            && retryAfter <= _maxRetryWait)
            return retryAfter;
        return null;
    }

    private async Task<(bool, object?)> AttemptAsync(string method, Route route, string url, string? bodyJson,
        Dictionary<string, object?> camelParams, CancellationToken ct)
    {
        var req = new HttpRequestMessage(new HttpMethod(route.HttpMethod), url);
        if (bodyJson != null) req.Content = new StringContent(bodyJson, Encoding.UTF8, "application/json");
        await ApplyHeadersAsync(req, route.HasBody, ct);

        HttpResponseMessage resp;
        try
        {
            resp = await _httpClient.SendAsync(req, ct);
        }
        catch (TaskCanceledException ex) when (!ct.IsCancellationRequested)
        {
            throw new ConnectionException($"Request to {req.RequestUri} timed out", ex);
        }
        catch (HttpRequestException ex)
        {
            throw new ConnectionException($"Failed to call {req.RequestUri}", ex);
        }

        if (resp.StatusCode is System.Net.HttpStatusCode.Unauthorized or System.Net.HttpStatusCode.Forbidden)
        {
            var status = (int)resp.StatusCode;
            var body = await resp.Content.ReadAsStringAsync(ct);
            throw AuthFailure(status, body, FailedMessage(method, status, ErrorBody.Parse(body)));
        }
        if (resp.StatusCode == System.Net.HttpStatusCode.NoContent) return (true, null);

        var body2 = await resp.Content.ReadAsStringAsync(ct);
        if (!resp.IsSuccessStatusCode)
        {
            var code = (int)resp.StatusCode;
            if (code == 404) throw new NotFoundException(FailedMessage(method, code, ErrorBody.Parse(body2)));
            throw RestError(method, code, body2, resp.Headers.RetryAfter?.Delta);
        }
        if (string.IsNullOrEmpty(body2)) return (true, null);

        var parsed = JsonSerializer.Deserialize<JsonElement>(body2);
        var raw = Casing.JsonElementToObject(parsed);
        if (route.Shape != null && raw is IDictionary<string, object?> dict)
            raw = route.Shape(raw, camelParams);
        else if (route.Shape != null) raw = route.Shape(raw, camelParams);
        return (true, raw);
    }

    private static TransportException RestError(string method, int status, string body, TimeSpan? retryAfter)
    {
        var error = ErrorBody.Parse(body);
        var message = FailedMessage(method, status, error);
        var code = error.Code;
        return status switch
        {
            400 when code == "invalid_limit" => new InvalidLimitException(message, status, body)
            {
                Code = code,
                RetryAfter = retryAfter,
                Max = error.Max,
            },
            400 => new BadRequestException(message, status, body) { Code = code, RetryAfter = retryAfter },
            409 => new ConflictException(message, status, body) { Code = code, RetryAfter = retryAfter },
            422 => new UnprocessableEntityException(message, status, body) { Code = code, RetryAfter = retryAfter },
            424 => new ExternalDatabaseException(message, status, body) { Code = code, RetryAfter = retryAfter },
            429 => new RateLimitException(message, status, body) { Code = code, RetryAfter = retryAfter },
            503 => new ServiceUnavailableException(message, status, body) { Code = code, RetryAfter = retryAfter },
            _ => new TransportException(message, status, body) { Code = code, RetryAfter = retryAfter },
        };
    }

    /// <summary>
    /// The fields of a NAMS error body. A <c>code</c> field is the code when
    /// there is one, with <c>error</c> as free text; otherwise <c>error</c>
    /// is the code.
    /// </summary>
    private sealed record ErrorBody(string? Code, string? Said, int? Max)
    {
        public static ErrorBody Parse(string body)
        {
            try
            {
                using var doc = JsonDocument.Parse(body);
                var root = doc.RootElement;
                if (root.ValueKind != JsonValueKind.Object) return new(null, null, null);
                string? Text(string name) =>
                    root.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() : null;
                int? max = root.TryGetProperty("max", out var m) && m.ValueKind == JsonValueKind.Number
                    && m.TryGetInt32(out var n) ? n : null;
                return new(Text("code") ?? Text("error"), Text("message") ?? Text("error"), max);
            }
            catch (JsonException)
            {
                return new(null, null, null);
            }
        }
    }

    private static AuthenticationException AuthFailure(int status, string body, string message) =>
        status == 403
            ? new ForbiddenException(message, status, body)
            : new AuthenticationException(message, status, body);

    /// <summary>
    /// <c>&lt;method&gt; failed: HTTP &lt;status&gt;</c>, then the code and the text where present, without
    /// repeating one.
    /// </summary>
    private static string FailedMessage(string method, int status, ErrorBody error)
    {
        var message = $"{method} failed: HTTP {status}";
        foreach (var part in new[] { error.Code, error.Said }.Where(p => !string.IsNullOrEmpty(p)).Distinct())
            message += $": {part}";
        return message;
    }

    private async Task ApplyHeadersAsync(HttpRequestMessage req, bool hasBody, CancellationToken ct)
    {
        if (hasBody && req.Content != null)
        {
            // Content-Type already set by StringContent
        }
        var token = _apiKey;
        if (_tokenProvider != null)
            token = await _tokenProvider(ct);
        if (!string.IsNullOrEmpty(token))
            req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
    }

    public void Dispose()
    {
        _httpClient.Dispose();
        GC.SuppressFinalize(this);
    }
}
