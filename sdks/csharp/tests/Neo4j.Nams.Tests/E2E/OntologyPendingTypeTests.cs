using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.E2E;

/// <summary>
/// The pending types of an ontology against NAMS dev. The test activates an
/// ontology of its own, which would change what the other e2e tests write, so
/// it runs only where RUN_ISOLATED_ONTOLOGY_TESTS is 1: in the csharp-ontology
/// job, whose workspace no other test shares.
/// </summary>
[Trait("Category", "E2E")]
public class OntologyPendingTypeTests : IClassFixture<HostedServiceFixture>
{
    private readonly HostedServiceFixture _fx;

    public OntologyPendingTypeTests(HostedServiceFixture fx) { _fx = fx; }

    private MemoryClient Client
    {
        get
        {
            Skip.If(_fx.Client == null, _fx.SkipReason);
            Skip.If(Environment.GetEnvironmentVariable("RUN_ISOLATED_ONTOLOGY_TESTS") != "1",
                "RUN_ISOLATED_ONTOLOGY_TESTS is not 1");
            return _fx.Client!;
        }
    }

    [SkippableFact]
    public async Task APendingTypeIsListedAndMappedToADeclaredType()
    {
        var client = Client;
        var before = await client.Ontology.GetActiveAsync();
        Assert.False(string.IsNullOrEmpty(before.VersionId), "no active version to bind back");
        var name = $"e2e-pending-{Guid.NewGuid():N}"[..20];
        var v1 = await client.Ontology.CreateAsync(new OntologyDocument
        {
            Domain = new DomainInfo { Id = name, Name = name },
            EntityTypes = { new EntityTypeDef { Label = "Hotel", PoleType = "LOCATION" } },
        }, validationMode: "permissive", message: "e2e: pending types");
        try
        {
            await client.Ontology.ActivateAsync(v1.Id);
            // A permissive ontology takes an entity of a type it does not declare, and queues the type.
            var entity = await client.LongTerm.AddEntityAsync($"Alpine Lodge {name}", "Lodge");
            try
            {
                var lodge = Assert.Single((await client.Ontology.ListPendingTypesAsync()).Where(p => p.Label == "Lodge"));
                Assert.Equal(("pending", 1, v1.Id, entity.Id), (lodge.Status, lodge.Count, lodge.VersionId, lodge.FirstSeenEntityId));
                var ofOntology = Assert.Single(await client.Ontology.ListPendingTypesAsync(v1.OntologyId));
                Assert.Equal((lodge.Id, lodge.Status, lodge.FirstSeenAt), (ofOntology.Id, ofOntology.Status, ofOntology.FirstSeenAt));

                var v2 = await client.Ontology.MapPendingTypeAsync(v1.OntologyId, lodge.Id, "Hotel");
                Assert.Equal((v1.OntologyId, 2, "permissive"), (v2.OntologyId, v2.Revision, v2.ValidationMode));
                Assert.NotNull(v2.Document);
                Assert.Equal(new Dictionary<string, string> { ["Lodge"] = "Hotel" }, v2.Document!.ExtractionAliases);
                var mapped = Assert.Single(await client.Ontology.ListPendingTypesAsync(v1.OntologyId));
                Assert.Equal((lodge.Id, "mapped", 1), (mapped.Id, mapped.Status, mapped.Count));
                Assert.Equal(v1.Id, (await client.Ontology.GetActiveAsync()).VersionId);
            }
            finally
            {
                await client.LongTerm.DeleteEntityAsync(entity.Id);
            }
        }
        finally
        {
            await client.Ontology.ActivateAsync(before.VersionId!);
            await client.Ontology.DeleteAsync(v1.OntologyId);
        }
    }
}
