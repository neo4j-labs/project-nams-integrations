using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class AuthTests
{
    public static TheoryData<string> RestOnlyMethods => new()
    {
        "ListApiKeysAsync", "CreateApiKeyAsync", "RevokeApiKeyAsync", "RotateApiKeyAsync", "RevealApiKeyAsync",
        "RefreshAccessTokenAsync",
        "Ontology.ListAsync", "Ontology.GetAsync", "Ontology.GetVersionAsync", "Ontology.GetActiveAsync",
        "Ontology.CloneTemplateAsync", "Ontology.CreateAsync", "Ontology.UpdateAsync", "Ontology.ActivateAsync",
        "Ontology.DeleteAsync", "Ontology.ImportDocumentAsync", "Ontology.DiffAsync", "Ontology.MigrateAsync",
        "Ontology.GetMigrationAsync", "Ontology.ListPendingTypesAsync", "Ontology.ListPendingTypesAsync of one ontology",
        "Ontology.MapPendingTypeAsync",
    };

    private static Task Call(MemoryClient client, string method) => method switch
    {
        "ListApiKeysAsync" => client.Auth.ListApiKeysAsync(),
        "CreateApiKeyAsync" => client.Auth.CreateApiKeyAsync("ci", ApiKeyCategory.Admin),
        "RevokeApiKeyAsync" => client.Auth.RevokeApiKeyAsync("k1"),
        "RotateApiKeyAsync" => client.Auth.RotateApiKeyAsync("k1"),
        "RevealApiKeyAsync" => client.Auth.RevealApiKeyAsync("k1"),
        "RefreshAccessTokenAsync" => client.Auth.RefreshAccessTokenAsync("r1"),
        "Ontology.ListAsync" => client.Ontology.ListAsync(),
        "Ontology.GetAsync" => client.Ontology.GetAsync("ont_1"),
        "Ontology.GetVersionAsync" => client.Ontology.GetVersionAsync("ont_1", 1),
        "Ontology.GetActiveAsync" => client.Ontology.GetActiveAsync(),
        "Ontology.CloneTemplateAsync" => client.Ontology.CloneTemplateAsync("legal"),
        "Ontology.CreateAsync" => client.Ontology.CreateAsync(new OntologyDocument()),
        "Ontology.UpdateAsync" => client.Ontology.UpdateAsync("ont_1", new OntologyDocument()),
        "Ontology.ActivateAsync" => client.Ontology.ActivateAsync("ov_1"),
        "Ontology.DeleteAsync" => client.Ontology.DeleteAsync("ont_1"),
        "Ontology.ImportDocumentAsync" => client.Ontology.ImportDocumentAsync(content: "{}"),
        "Ontology.DiffAsync" => client.Ontology.DiffAsync("ont_1", 1, 2),
        "Ontology.MigrateAsync" => client.Ontology.MigrateAsync("ont_1", "ov_1", "ov_2", new List<TypeMapping>()),
        "Ontology.GetMigrationAsync" => client.Ontology.GetMigrationAsync("mig_1"),
        "Ontology.ListPendingTypesAsync" => client.Ontology.ListPendingTypesAsync(),
        "Ontology.ListPendingTypesAsync of one ontology" => client.Ontology.ListPendingTypesAsync("ont_1"),
        "Ontology.MapPendingTypeAsync" => client.Ontology.MapPendingTypeAsync("ont_1", "pt_1", "Case"),
        _ => throw new ArgumentOutOfRangeException(nameof(method)),
    };

    // Nothing listens on the endpoint, so a request would fail with a ConnectionException instead.
    [Theory]
    [MemberData(nameof(RestOnlyMethods))]
    public async Task RestOnlyMethod_IsNotSupportedOnTheBridge_BeforeAnyRequest(string method)
    {
        using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = "http://127.0.0.1:9",
            Transport = TransportMode.Bridge,
        });

        await Assert.ThrowsAsync<NotSupportedException>(() => Call(client, method));
    }
}
