using System.Text.Json;
using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.E2E;

/// <summary>
/// The ontology methods against NAMS dev. The other e2e tests share the
/// workspace, and a strict ontology would refuse their entity writes, so no
/// test here calls ActivateAsync or MigrateAsync.
/// </summary>
[Trait("Category", "E2E")]
public class OntologyTests : IClassFixture<HostedServiceFixture>
{
    private const string Template = "conservation";
    private const string CloneName = Template + "-clone";

    private readonly HostedServiceFixture _fx;

    public OntologyTests(HostedServiceFixture fx) { _fx = fx; }

    private MemoryClient Client
    {
        get
        {
            Skip.If(_fx.Client == null, _fx.SkipReason);
            return _fx.Client!;
        }
    }

    private static string Json(object? value) => JsonSerializer.Serialize(value);

    [SkippableFact]
    public async Task AnOntologyIsClonedRevisedDiffedAndDeleted()
    {
        var before = await Client.Ontology.GetActiveAsync();
        var summaries = await Client.Ontology.ListAsync();
        Assert.Contains(Template, summaries.Select(s => s.Name));
        // A run that was cancelled leaves its clone, and NAMS refuses a second one.
        foreach (var stale in summaries.Where(s => s.Name == CloneName && !s.IsSystem))
            await Client.Ontology.DeleteAsync(stale.Id);

        var v1 = await Client.Ontology.CloneTemplateAsync(Template);
        try
        {
            Assert.Equal(1, v1.Revision);
            Assert.NotEmpty(v1.Document!.EntityTypes);

            var detail = await Client.Ontology.GetAsync(v1.OntologyId);
            Assert.Equal(CloneName, detail.Record.Name);
            Assert.Contains(v1.Id, detail.Versions.Select(v => v.Id));

            var v2 = await Client.Ontology.UpdateAsync(v1.OntologyId, v1.Document!, validationMode: "strict",
                message: "e2e: strict validation");
            Assert.Equal((2, "e2e: strict validation"), (v2.Revision, v2.Message));
            Assert.Equal(Json(v1.Document), Json(v2.Document));

            var first = await Client.Ontology.GetVersionAsync(v1.OntologyId, 1);
            Assert.Equal((v1.Id, 1, Json(v1.Document)), (first.Id, first.Revision, Json(first.Document)));

            var diff = await Client.Ontology.DiffAsync(v1.OntologyId, 1, 2);
            Assert.Equal((1, 2), (diff.FromRevision, diff.ToRevision));
            Assert.Empty(diff.EntityTypes.Added);
            Assert.Empty(diff.EntityTypes.Removed);

            Assert.Equal(Json(before), Json(await Client.Ontology.GetActiveAsync()));
        }
        finally
        {
            await Client.Ontology.DeleteAsync(v1.OntologyId);
        }

        await Assert.ThrowsAsync<NotFoundException>(() => Client.Ontology.GetAsync(v1.OntologyId));
    }

    [SkippableFact]
    public async Task ImportDocumentConvertsAnArrowsDocumentWithoutStoringIt()
    {
        var count = (await Client.Ontology.ListAsync()).Count;

        var draft = await Client.Ontology.ImportDocumentAsync(
            content: """
                {"nodes":[{"id":"n0","labels":["Hotel"],"properties":{"stars":"integer"}},{"id":"n1","labels":["City"],"properties":{}}],
                 "relationships":[{"id":"r0","type":"LOCATED_IN","fromId":"n0","toId":"n1","properties":{}}]}
                """,
            format: "arrows");

        Assert.Equal("arrows", draft.DetectedFormat);
        var labels = draft.Document!.EntityTypes.Select(e => e.Label).ToList();
        Assert.Contains("Hotel", labels);
        Assert.Contains("City", labels);
        Assert.Equal(count, (await Client.Ontology.ListAsync()).Count);
    }

    [SkippableFact]
    public async Task CreateStoresADocumentAsANewOntology()
    {
        var name = $"e2e-created-{Guid.NewGuid().ToString("N")[..8]}";
        var schema = (await Client.Ontology.GetActiveAsync()).Document;
        Assert.NotNull(schema);
        schema.Domain = new DomainInfo { Id = name, Name = name };

        var v = await Client.Ontology.CreateAsync(schema, message: "e2e");
        try
        {
            Assert.Equal((1, "e2e"), (v.Revision, v.Message));
            Assert.Equal((name, name), (v.Document!.Domain!.Id, v.Document.Domain.Name));
            Assert.Contains(name, (await Client.Ontology.ListAsync()).Select(s => s.Name));
        }
        finally
        {
            await Client.Ontology.DeleteAsync(v.OntologyId);
        }
    }
}
