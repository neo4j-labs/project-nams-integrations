using Neo4j.Nams.Errors;

namespace Neo4j.Nams;

internal static class User
{
    /// <summary>The user to send as <c>user_id</c>. NAMS reads an empty user as none, which widens a read to every user's memory.</summary>
    internal static string? Param(string method, string? userId) =>
        userId is not null && string.IsNullOrWhiteSpace(userId)
            ? throw new ValidationException($"{method}: userId must not be blank")
            : userId;
}
