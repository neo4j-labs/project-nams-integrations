using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using NJsonSchema;
using NSwag;

namespace Neo4j.Nams.Tests.Contract;

/// <summary>A request as the stub captured it. <c>Body</c> is the raw JSON text, or null.</summary>
public sealed record CapturedRequest(
    string Method,
    string Path,
    Dictionary<string, string>? Query = null,
    Dictionary<string, string>? Headers = null,
    string? Body = null)
{
    public Dictionary<string, string> QueryValues => Query ?? new();
    public Dictionary<string, string> HeaderValues => Headers ?? new();

    public static Dictionary<string, string> ParseQuery(string query)
    {
        var values = new Dictionary<string, string>();
        foreach (var pair in query.TrimStart('?').Split('&', StringSplitOptions.RemoveEmptyEntries))
        {
            var parts = pair.Split('=', 2);
            values[Uri.UnescapeDataString(parts[0])] = parts.Length > 1 ? Uri.UnescapeDataString(parts[1].Replace('+', ' ')) : "";
        }
        return values;
    }
}

public sealed record Fixture(string Operation, int Status, string? Body)
{
    public static string FileName(string operation)
    {
        var parts = operation.Split(' ', 2);
        return parts[0].ToLowerInvariant() + parts[1].Replace("{", "").Replace("}", "").Replace('/', '-') + ".json";
    }

    public static Fixture? Find(string operation)
    {
        var path = System.IO.Path.Combine(PinnedSpec.ContractDir, "fixtures", FileName(operation));
        if (!File.Exists(path)) return null;
        var node = JsonNode.Parse(File.ReadAllText(path))!;
        var body = node["body"];
        return new Fixture(node["operation"]!.GetValue<string>(), node["status"]!.GetValue<int>(), body?.ToJsonString());
    }

    public static Fixture For(string operation) =>
        Find(operation) ?? throw new FileNotFoundException($"no fixture for {operation}");
}

/// <summary>
/// Contract-test harness: validates captured REST requests, and response
/// bodies, against the pinned spec (<c>contract/nams-openapi.json</c>).
/// </summary>
public sealed class PinnedSpec
{
    private static readonly string[] HttpMethods = { "get", "put", "post", "delete", "options", "head", "patch", "trace" };
    private static readonly Lazy<PinnedSpec> Pinned = new(() =>
        new PinnedSpec(File.ReadAllText(System.IO.Path.Combine(ContractDir, "nams-openapi.json"))));

    public static PinnedSpec Instance => Pinned.Value;

    public static string ContractDir { get; } = FindContractDir();

    private readonly OpenApiDocument _doc;
    private readonly List<(string Template, Regex Pattern)> _templates;

    public PinnedSpec(string json)
    {
        _doc = OpenApiDocument.FromJsonAsync(CloseObjectSchemas(json)).GetAwaiter().GetResult();
        // A literal segment wins over a parameter: /v1/entities/graph over /v1/entities/{id}.
        _templates = _doc.Paths.Keys
            .OrderBy(t => t.Count(c => c == '{')).ThenBy(t => t, StringComparer.Ordinal)
            .Select(t => (t, new Regex("^" + Regex.Replace(Regex.Escape(t), @"\\\{[^/]+?}", "[^/]+") + "$")))
            .ToList();
    }

    /// <summary>
    /// Makes each object schema that lists properties, and sets no
    /// additionalProperties, closed: NAMS decodes request bodies strictly, and
    /// the spec cannot say so.
    /// </summary>
    public static string CloseObjectSchemas(string json)
    {
        var spec = JsonNode.Parse(json)!.AsObject();
        void Close(JsonNode? node)
        {
            if (node is not JsonObject s) return;
            if (s["properties"] is JsonObject properties)
            {
                if (!s.ContainsKey("additionalProperties")) s["additionalProperties"] = false;
                foreach (var (_, child) in properties) Close(child);
            }
            if (s["additionalProperties"] is JsonObject additional) Close(additional);
            Close(s["items"]);
            foreach (var key in new[] { "allOf", "oneOf", "anyOf" })
                if (s[key] is JsonArray parts) foreach (var part in parts) Close(part);
        }
        if (spec["components"]?["schemas"] is JsonObject schemas)
            foreach (var (_, schema) in schemas) Close(schema);
        foreach (var (_, item) in spec["paths"]!.AsObject())
        {
            foreach (var method in HttpMethods)
            {
                if (item![method] is not JsonObject op) continue;
                if (op["parameters"] is JsonArray parameters)
                    foreach (var p in parameters) Close(p!["schema"]);
                var bodies = new List<JsonNode?> { op["requestBody"] };
                if (op["responses"] is JsonObject responses) bodies.AddRange(responses.Select(r => r.Value));
                foreach (var body in bodies)
                    if (body?["content"] is JsonObject content)
                        foreach (var (_, media) in content) Close(media!["schema"]);
            }
        }
        return spec.ToJsonString();
    }

    /// <summary>The operation (<c>METHOD /path</c>) that a request matches, or null.</summary>
    public string? OperationOf(CapturedRequest request)
    {
        var template = Match(request.Method, request.Path);
        return template == null ? null : $"{request.Method.ToUpperInvariant()} {template}";
    }

    private string? Match(string method, string path) =>
        _templates.FirstOrDefault(t => t.Pattern.IsMatch(path) && _doc.Paths[t.Template].ContainsKey(method.ToLowerInvariant())).Template;

    /// <summary>The ways a request breaks the spec: empty when it matches.</summary>
    public List<string> ValidateRequest(CapturedRequest request)
    {
        var template = Match(request.Method, request.Path);
        if (template == null) return new() { $"{request.Method} {request.Path}: no operation of the pinned spec matches" };
        var operation = _doc.Paths[template][request.Method.ToLowerInvariant()];
        var errors = new List<string>();

        var segments = request.Path.Split('/');
        var templateSegments = template.Split('/');
        foreach (var parameter in operation.ActualParameters.Where(p => p.Kind != OpenApiParameterKind.Body))
        {
            string? value = parameter.Kind switch
            {
                OpenApiParameterKind.Path => Uri.UnescapeDataString(segments[Array.IndexOf(templateSegments, "{" + parameter.Name + "}")]),
                OpenApiParameterKind.Query => request.QueryValues.GetValueOrDefault(parameter.Name),
                OpenApiParameterKind.Header => request.HeaderValues.FirstOrDefault(h => string.Equals(h.Key, parameter.Name, StringComparison.OrdinalIgnoreCase)).Value,
                _ => null,
            };
            if (value == null)
            {
                if (parameter.IsRequired) errors.Add($"{parameter.Kind} parameter {parameter.Name} is required");
                continue;
            }
            var schema = parameter.ActualSchema;
            foreach (var e in schema.Validate(ParameterJson(schema, value)))
                errors.Add($"{parameter.Kind} parameter {parameter.Name}: {e.Kind}");
        }
        foreach (var name in request.QueryValues.Keys)
        {
            if (!operation.ActualParameters.Any(p => p.Kind == OpenApiParameterKind.Query && p.Name == name))
                errors.Add($"query parameter {name} is not declared");
        }

        if (!SatisfiesSecurity(operation, request.HeaderValues))
            errors.Add("the Authorization header that the operation's security requires is missing");

        var bodySchema = operation.RequestBody?.Content.TryGetValue("application/json", out var media) == true ? media.Schema : null;
        if (request.Body != null)
        {
            if (bodySchema == null) errors.Add($"{request.Method} {template} declares no request body");
            else errors.AddRange(Describe(bodySchema.ActualSchema.Validate(request.Body)));
        }
        else if (operation.RequestBody?.IsRequired == true)
        {
            errors.Add($"{request.Method} {template} requires a request body");
        }
        return errors;
    }

    /// <summary>The ways a response body breaks the schema of one status of an operation.</summary>
    public List<string> ValidateResponse(string operationName, int status, string? body)
    {
        var parts = operationName.Split(' ', 2);
        if (!_doc.Paths.TryGetValue(parts[1], out var item) || !item.TryGetValue(parts[0].ToLowerInvariant(), out var operation))
            return new() { $"the pinned spec has no {operationName}" };
        if (!operation.Responses.TryGetValue(status.ToString(), out var response))
            return new() { $"{operationName} declares no {status} response" };
        var schema = response.Content.TryGetValue("application/json", out var media) ? media.Schema : null;
        if (schema == null) return body == null || body == "null" ? new() : new() { $"{operationName} {status} declares no body" };
        return Describe(schema.ActualSchema.Validate(body ?? "null")).ToList();
    }

    private bool SatisfiesSecurity(OpenApiOperation operation, Dictionary<string, string> headers)
    {
        var requirements = operation.Security ?? _doc.Security;
        if (requirements == null || requirements.Count == 0) return true;
        return requirements.Any(requirement => requirement.Keys.All(name =>
        {
            var scheme = _doc.Components.SecuritySchemes[name];
            if (scheme.Type != OpenApiSecuritySchemeType.ApiKey || scheme.In != OpenApiSecurityApiKeyLocation.Header) return true;
            return headers.Keys.Any(h => string.Equals(h, scheme.Name, StringComparison.OrdinalIgnoreCase));
        }));
    }

    /// <summary>A query or path value as the JSON its schema type reads.</summary>
    private static string ParameterJson(JsonSchema schema, string value)
    {
        var literal = schema.Type switch
        {
            JsonObjectType.Integer when long.TryParse(value, out _) => value,
            JsonObjectType.Number when double.TryParse(value, System.Globalization.CultureInfo.InvariantCulture, out _) => value,
            JsonObjectType.Boolean when value is "true" or "false" => value,
            _ => null,
        };
        return literal ?? JsonSerializer.Serialize(value);
    }

    private static IEnumerable<string> Describe(IEnumerable<NJsonSchema.Validation.ValidationError> errors)
    {
        foreach (var e in errors)
        {
            if (e is NJsonSchema.Validation.ChildSchemaValidationError child)
            {
                foreach (var nested in Describe(child.Errors.SelectMany(x => x.Value))) yield return nested;
                continue;
            }
            yield return $"{e.Path}: {e.Kind}{(e.Property != null ? " " + e.Property : "")}";
        }
    }

    /// <summary>
    /// The methods that coverage.json maps for a language, each with its operation. A method
    /// that sends two operations has one entry for each, named <c>method (OPERATION)</c>.
    /// </summary>
    public static Dictionary<string, string> Coverage(string language)
    {
        var manifest = JsonNode.Parse(File.ReadAllText(System.IO.Path.Combine(ContractDir, "coverage.json")))!.AsObject();
        var byMethod = new Dictionary<string, List<string>>();
        foreach (var (operation, entry) in manifest)
        {
            if (entry![language] is JsonValue value && value.GetValue<string>() is var method && method != "pending")
            {
                if (!byMethod.TryGetValue(method, out var operations)) byMethod[method] = operations = new List<string>();
                operations.Add(operation);
            }
        }
        var tests = new Dictionary<string, string>();
        foreach (var (method, operations) in byMethod)
            foreach (var operation in operations)
                tests[operations.Count == 1 ? method : $"{method} ({operation})"] = operation;
        return tests;
    }

    private static string FindContractDir()
    {
        for (var dir = new DirectoryInfo(AppContext.BaseDirectory); dir != null; dir = dir.Parent)
        {
            var candidate = System.IO.Path.Combine(dir.FullName, "contract");
            if (File.Exists(System.IO.Path.Combine(candidate, "nams-openapi.json"))) return candidate;
        }
        throw new DirectoryNotFoundException("contract/nams-openapi.json is not above " + AppContext.BaseDirectory);
    }
}

/// <summary>
/// A local NAMS stand-in: captures each request, and answers it with the
/// fixture of the operation it matches (404 when there is none).
/// </summary>
public sealed class ContractStub : IDisposable
{
    private readonly HttpListener _listener = new();
    private readonly PinnedSpec _spec;
    private readonly Task _loop;
    private readonly List<CapturedRequest> _requests = new();

    public string Url { get; }

    public ContractStub(PinnedSpec spec)
    {
        _spec = spec;
        var probe = new TcpListener(IPAddress.Loopback, 0);
        probe.Start();
        var port = ((IPEndPoint)probe.LocalEndpoint).Port;
        probe.Stop();
        Url = $"http://127.0.0.1:{port}";
        _listener.Prefixes.Add(Url + "/");
        _listener.Start();
        _loop = Task.Run(Serve);
    }

    public IReadOnlyList<CapturedRequest> Requests
    {
        get { lock (_requests) return _requests.ToList(); }
    }

    private async Task Serve()
    {
        while (_listener.IsListening)
        {
            HttpListenerContext context;
            try { context = await _listener.GetContextAsync(); }
            catch (Exception) { return; }
            var req = context.Request;
            string? body = null;
            if (req.HasEntityBody)
            {
                using var reader = new StreamReader(req.InputStream, Encoding.UTF8);
                body = await reader.ReadToEndAsync();
            }
            var query = new Dictionary<string, string>();
            foreach (var key in req.QueryString.AllKeys) if (key != null) query[key] = req.QueryString[key]!;
            var headers = new Dictionary<string, string>();
            foreach (var key in req.Headers.AllKeys) if (key != null) headers[key] = req.Headers[key]!;
            var captured = new CapturedRequest(req.HttpMethod, req.Url!.AbsolutePath, query, headers, string.IsNullOrEmpty(body) ? null : body);
            lock (_requests) _requests.Add(captured);

            var operation = _spec.OperationOf(captured);
            var fixture = operation == null ? null : Fixture.Find(operation);
            var res = context.Response;
            if (fixture == null)
            {
                res.StatusCode = 404;
                await Write(res, """{"error":"no fixture"}""");
            }
            else if (fixture.Body == null || fixture.Body == "null")
            {
                res.StatusCode = fixture.Status;
                res.Close();
            }
            else
            {
                res.StatusCode = fixture.Status;
                await Write(res, fixture.Body);
            }
        }
    }

    private static async Task Write(HttpListenerResponse res, string json)
    {
        var bytes = Encoding.UTF8.GetBytes(json);
        res.ContentType = "application/json";
        res.ContentLength64 = bytes.Length;
        await res.OutputStream.WriteAsync(bytes);
        res.Close();
    }

    public void Dispose()
    {
        _listener.Stop();
        _listener.Close();
        try { _loop.Wait(TimeSpan.FromSeconds(5)); } catch (AggregateException) { }
    }
}
