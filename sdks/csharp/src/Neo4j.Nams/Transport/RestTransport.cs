using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using System.Web;
using Neo4j.Nams.Errors;
using static Neo4j.Nams.Transport.RestRoutes;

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
/// through the request and result mapping of each route (<see cref="RestRoutes"/>).
/// Bridge methods that have no REST equivalent throw <see cref="NotSupportedException"/>.
/// </summary>
public class RestTransport : ITransport, IDisposable
{
    private readonly string _endpoint;
    private readonly string? _apiKey;
    private readonly TokenProvider? _tokenProvider;
    private readonly HttpClient _httpClient;
    private readonly TimeSpan _timeout;
    private readonly int _maxRetries;
    private readonly TimeSpan _maxRetryWait;
    private readonly string? _workspaceId;

    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        DefaultIgnoreCondition = System.Text.Json.Serialization.JsonIgnoreCondition.WhenWritingNull
    };

    public RestTransport(string endpoint, string? apiKey = null, TimeSpan? timeout = null,
        TokenProvider? tokenProvider = null, IDictionary<string, string>? headers = null,
        int maxRetries = DefaultMaxRetries, TimeSpan? maxRetryWait = null, string? workspaceId = null)
    {
        _endpoint = endpoint.TrimEnd('/');
        _workspaceId = string.IsNullOrEmpty(workspaceId) ? null : workspaceId;
        _maxRetries = maxRetries;
        _maxRetryWait = maxRetryWait ?? DefaultMaxRetryWait;
        _apiKey = apiKey;
        _tokenProvider = tokenProvider;
        _timeout = timeout ?? TimeSpan.FromSeconds(30);
        if (_timeout <= TimeSpan.Zero && _timeout != Timeout.InfiniteTimeSpan)
            throw new ArgumentOutOfRangeException(nameof(timeout), timeout, "The timeout must be positive or infinite.");
        // Each request times out on its own token, so that a route can wait longer than the others.
        _httpClient = new HttpClient { Timeout = Timeout.InfiniteTimeSpan };
        if (headers != null)
        {
            foreach (var kv in headers)
                _httpClient.DefaultRequestHeaders.TryAddWithoutValidation(kv.Key, kv.Value);
        }
    }

    public async Task<T?> RequestAsync<T>(string method, Dictionary<string, object?>? parameters = null, CancellationToken ct = default)
    {
        var (success, raw) = await ExecuteAsync(method, parameters, ct);
        if (!success) return default;
        if (raw == null) return default;
        if (raw is byte[] bytes && bytes is T file) return file;

        // Re-marshal to typed result.
        var json = JsonSerializer.Serialize(raw, JsonOptions);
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
            using var resp = await SendAsync(req, _timeout, ct);
            if (resp.StatusCode is System.Net.HttpStatusCode.Unauthorized or System.Net.HttpStatusCode.Forbidden)
            {
                var status = (int)resp.StatusCode;
                throw AuthFailure(status, await resp.Content.ReadAsStringAsync(ct), $"Authentication failed: {status}");
            }
            if (resp.StatusCode == System.Net.HttpStatusCode.BadRequest)
                throw RestError("connect", 400, await resp.Content.ReadAsStringAsync(ct), resp.Headers.RetryAfter?.Delta);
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

        IReadOnlyDictionary<string, object?> args = parameters ?? new Dictionary<string, object?>();
        route = route.Scoped(args);
        if (route.MissingParam(args) is { } missing)
            throw new ValidationException($"Method '{method}' needs '{missing}' on the REST transport: NAMS requires it.");
        if (route.Invalid?.Invoke(args) is { } needs)
            throw new ValidationException($"Method '{method}' needs {needs} on the REST transport: NAMS requires it.");

        var path = route.Path;
        foreach (var (param, placeholder) in route.PathParams ?? new FieldMap())
        {
            if (!args.TryGetValue(param, out var v) || v == null || (v is string s && s.Length == 0))
                throw new TransportException($"Missing path param '{param}' for method '{method}'", 400, null);
            path = path.Replace("{" + (string)placeholder + "}", Uri.EscapeDataString(v.ToString()!));
        }

        var pairs = Send(args, route.Query ?? new FieldMap())
            .Select(kv => $"{kv.Key}={HttpUtility.UrlEncode(kv.Value!.ToString())}")
            .ToList();
        var qs = pairs.Count > 0 ? "?" + string.Join("&", pairs) : "";

        string? bodyJson = null;
        if (route.Body != null)
            bodyJson = JsonSerializer.Serialize(Send(args, route.Body), JsonOptions);

        var url = $"{_endpoint}{path}{qs}";
        var (success, result) = await SendWithRetriesAsync(method, route, url, bodyJson, args, ct);
        if (route.FollowedBy?.Invoke(args, result) is var (next, nextParams))
            return await ExecuteAsync(next, nextParams, ct);
        return (success, result);
    }

    /// <summary>Sends one request of <paramref name="route"/>, with its retries, and reads the reply.</summary>
    private async Task<(bool, object?)> SendWithRetriesAsync(string method, Route route, string url, string? bodyJson,
        IReadOnlyDictionary<string, object?> args, CancellationToken ct)
    {
        for (var retries = 0; ; retries++)
        {
            try
            {
                var (success, raw) = await AttemptAsync(method, route, url, bodyJson, ct);
                return (success, raw == null || route.Result == null ? raw : route.Result(raw, args));
            }
            catch (MemoryException ex) when (RetryWait(ex, route.HttpMethod, retries) is { } wait)
            {
                await Task.Delay(wait, ct);
            }
            catch (NotFoundException) when (route.NotFoundIsNull)
            {
                return (true, null);
            }
        }
    }

    private const string WorkspaceHeader = "X-Workspace-Id";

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
        CancellationToken ct)
    {
        var req = new HttpRequestMessage(new HttpMethod(route.HttpMethod), url);
        if (bodyJson != null) req.Content = new StringContent(bodyJson, Encoding.UTF8, "application/json");
        await ApplyHeadersAsync(req, bodyJson != null, ct, inWorkspace: !route.AccountLevel);

        HttpResponseMessage resp;
        try
        {
            resp = await SendAsync(req, TimeoutFor(route), ct);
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
        if (route.Binary && resp.IsSuccessStatusCode) return (true, await resp.Content.ReadAsByteArrayAsync(ct));

        var body2 = await resp.Content.ReadAsStringAsync(ct);
        if (!resp.IsSuccessStatusCode)
        {
            var code = (int)resp.StatusCode;
            if (code == 404) throw new NotFoundException(FailedMessage(method, code, ErrorBody.Parse(body2)));
            throw RestError(method, code, body2, resp.Headers.RetryAfter?.Delta);
        }
        if (string.IsNullOrEmpty(body2)) return (true, null);

        return (true, FromJson(JsonSerializer.Deserialize<JsonElement>(body2)));
    }

    private TimeSpan TimeoutFor(Route route) =>
        route.MinTimeout is { } min && _timeout != Timeout.InfiniteTimeSpan && min > _timeout ? min : _timeout;

    /// <summary>Sends <paramref name="req"/>, cancelling it after <paramref name="timeout"/> or on <paramref name="ct"/>.</summary>
    private async Task<HttpResponseMessage> SendAsync(HttpRequestMessage req, TimeSpan timeout, CancellationToken ct)
    {
        using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        cts.CancelAfter(timeout);
        return await _httpClient.SendAsync(req, cts.Token);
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

    private async Task ApplyHeadersAsync(HttpRequestMessage req, bool hasBody, CancellationToken ct, bool inWorkspace = true)
    {
        if (hasBody && req.Content != null)
        {
            // Content-Type already set by StringContent
        }
        if (inWorkspace && _workspaceId != null && !_httpClient.DefaultRequestHeaders.Contains(WorkspaceHeader))
            req.Headers.TryAddWithoutValidation(WorkspaceHeader, _workspaceId);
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
