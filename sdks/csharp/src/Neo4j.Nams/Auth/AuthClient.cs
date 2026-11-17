using Neo4j.Nams.Models;
using Neo4j.Nams.ShortTerm;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.Auth;

/// <summary>
/// API-key and OAuth refresh management. Hosted service only. The key methods
/// accept a user token or an admin key: NAMS answers a workspace key or an MCP
/// OAuth token with 403 (<see cref="Errors.ForbiddenException"/>).
/// </summary>
public class AuthClient
{
    private readonly ITransport _transport;

    internal AuthClient(ITransport transport) { _transport = transport; }

    /// <summary>The caller's API keys, of every workspace, without their plaintext.</summary>
    public async Task<List<ApiKey>> ListApiKeysAsync(CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<ApiKey>>("list_api_keys", new(), ct);
        return result ?? new List<ApiKey>();
    }

    /// <summary>
    /// Creates an API key; NAMS sets its scopes from <paramref name="category"/>.
    /// A workspace key needs <paramref name="workspaceId"/>; NAMS refuses
    /// <paramref name="workspaceId"/> and <paramref name="allowProvision"/> for an
    /// admin key. The plaintext is returned only here.
    /// </summary>
    /// <param name="allowProvision">Lets a workspace key provision its workspace's managed database.</param>
    public async Task<ApiKey> CreateApiKeyAsync(string label, ApiKeyCategory category, string? workspaceId = null,
        bool? allowProvision = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ApiKey>("create_api_key", new()
        {
            ["label"] = label,
            ["category"] = category.ToWireString(),
            ["workspace_id"] = workspaceId,
            ["allow_provision"] = allowProvision
        }, ct);
        return result!;
    }

    public async Task RevokeApiKeyAsync(string keyId, CancellationToken ct = default)
    {
        await _transport.RequestAsync("revoke_api_key", new() { ["key_id"] = keyId }, ct);
    }

    /// <summary>
    /// Mints a key with the label and scopes of <paramref name="keyId"/>, revokes
    /// <paramref name="keyId"/>, and returns the new key with its plaintext.
    /// </summary>
    public async Task<ApiKey> RotateApiKeyAsync(string keyId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ApiKey>("rotate_api_key", new() { ["key_id"] = keyId }, ct);
        return result!;
    }

    public async Task<ApiKey> RevealApiKeyAsync(string keyId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ApiKey>("reveal_api_key", new() { ["key_id"] = keyId }, ct);
        return result!;
    }

    /// <summary>
    /// Exchanges a refresh token for a fresh access/refresh pair. A refresh token that NAMS
    /// refuses, such as one from an MCP OAuth grant, throws <see cref="Errors.AuthenticationException"/>.
    /// </summary>
    public async Task<AccessTokenPair> RefreshAccessTokenAsync(string refreshToken, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<AccessTokenPair>("refresh_access_token", new()
        {
            ["refresh_token"] = refreshToken
        }, ct);
        return result!;
    }
}
