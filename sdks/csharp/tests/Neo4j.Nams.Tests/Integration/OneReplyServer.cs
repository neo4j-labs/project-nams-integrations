using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using Neo4j.Nams.Models;

namespace Neo4j.Nams.Tests.Integration;

/// <summary>Answers every request with one reply and keeps the last request body.</summary>
internal sealed class OneReplyServer : IDisposable
{
    private readonly HttpListener _listener = new();
    private readonly int _status;
    private readonly string _body;
    private readonly string _url;

    public JsonElement? Sent { get; private set; }

    public string? SentQuery { get; private set; }

    /// <summary>The X-Workspace-Id of each request, null where there was none.</summary>
    public List<string?> WorkspaceHeaders { get; } = new();

    public OneReplyServer(int status, string body)
    {
        _status = status;
        _body = body;
        var probe = new TcpListener(IPAddress.Loopback, 0);
        probe.Start();
        var port = ((IPEndPoint)probe.LocalEndpoint).Port;
        probe.Stop();
        _url = $"http://127.0.0.1:{port}";
        _listener.Prefixes.Add(_url + "/");
        _listener.Start();
        _ = Task.Run(Serve);
    }

    /// <summary>A client of the server: REST at <c>/v1</c>, the bridge transport at <c>""</c>.</summary>
    public MemoryClient Client(string path = "/v1", Action<MemoryClientOptions>? configure = null)
    {
        var options = new MemoryClientOptions { Endpoint = _url + path, ApiKey = "nams_test_key" };
        configure?.Invoke(options);
        return new MemoryClient(options);
    }

    private async Task Serve()
    {
        while (_listener.IsListening)
        {
            HttpListenerContext context;
            try { context = await _listener.GetContextAsync(); }
            catch (Exception) { return; }
            SentQuery = context.Request.Url?.Query;
            WorkspaceHeaders.Add(context.Request.Headers["X-Workspace-Id"]);
            using (var reader = new StreamReader(context.Request.InputStream))
            {
                var text = await reader.ReadToEndAsync();
                if (text.Length > 0) Sent = JsonDocument.Parse(text).RootElement.Clone();
            }
            var bytes = Encoding.UTF8.GetBytes(_body);
            context.Response.StatusCode = _status;
            context.Response.ContentType = "application/json";
            await context.Response.OutputStream.WriteAsync(bytes);
            context.Response.Close();
        }
    }

    public void Dispose() => _listener.Close();
}
