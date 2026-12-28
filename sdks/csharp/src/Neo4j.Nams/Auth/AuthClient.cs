using Neo4j.Nams.Models;
using Neo4j.Nams.ShortTerm;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.Auth;

/// <summary>
/// API-key and OAuth refresh management. Hosted service only. NAMS decides which
/// credential may call each key method, and refuses another with 403
/// (<see cref="Errors.ForbiddenException"/>). A user token may call them all; a
/// Workspace API key or an MCP OAuth token, none.
/// </summary>
public class AuthClient
{
    private readonly ITransport _transport;

    internal AuthClient(ITransport transport) { _transport = transport; }

    /// <summary>
    /// The caller's API keys, of every workspace, without their plaintext. Needs a
    /// user token or an Admin API key.
    /// </summary>
    public async Task<List<ApiKey>> ListApiKeysAsync(CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<ApiKey>>("list_api_keys", new(), ct);
        return result ?? new List<ApiKey>();
    }

    /// <summary>
    /// Creates an API key; NAMS sets its scopes from <paramref name="category"/>.
    /// A workspace key needs <paramref name="workspaceId"/>; NAMS refuses
    /// <paramref name="workspaceId"/> and <paramref name="allowProvision"/> for
    /// another key. The result has the plaintext, which
    /// <see cref="ListApiKeysAsync"/> leaves out.
    /// <para>
    /// Needs a user token, or an Admin API key that does not expire before the new
    /// key: for a later expiry NAMS answers 400 <c>invalid_expires_in_minutes</c>
    /// (<see cref="Errors.BadRequestException"/>). A Lifecycle API key creates only
    /// workspace keys, for workspaces that it created.
    /// </para>
    /// </summary>
    /// <param name="label">The key's label.</param>
    /// <param name="category">The kind of the key.</param>
    /// <param name="workspaceId">The workspace that a workspace key is bound to.</param>
    /// <param name="allowProvision">Lets a workspace key provision its workspace's managed database.</param>
    /// <param name="expiresInMinutes">
    /// The key's lifetime, from 5 to 1440; another value throws
    /// <see cref="Errors.ValidationException"/>. A key without one lives 90 days.
    /// </param>
    /// <param name="ct">Cancels the request and the wait before a retry.</param>
    public async Task<ApiKey> CreateApiKeyAsync(string label, ApiKeyCategory category, string? workspaceId = null,
        bool? allowProvision = null, int? expiresInMinutes = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ApiKey>("create_api_key", new()
        {
            ["label"] = label,
            ["category"] = category.ToWireString(),
            ["workspace_id"] = workspaceId,
            ["allow_provision"] = allowProvision,
            ["expires_in_minutes"] = expiresInMinutes
        }, ct);
        return result!;
    }

    /// <summary>Revokes an API key. Needs a user token or an Admin API key.</summary>
    public async Task RevokeApiKeyAsync(string keyId, CancellationToken ct = default)
    {
        await _transport.RequestAsync("revoke_api_key", new() { ["key_id"] = keyId }, ct);
    }

    /// <summary>
    /// Mints a key with the label and scopes of <paramref name="keyId"/>, and its
    /// lifetime from the start, revokes <paramref name="keyId"/>, and returns the
    /// new key with its plaintext. Needs a user token: no API key can rotate a key,
    /// itself included.
    /// </summary>
    public async Task<ApiKey> RotateApiKeyAsync(string keyId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ApiKey>("rotate_api_key", new() { ["key_id"] = keyId }, ct);
        return result!;
    }

    /// <summary>
    /// Returns the plaintext of a stored API key. Needs a user token, or an Admin
    /// API key that reveals itself.
    /// </summary>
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
