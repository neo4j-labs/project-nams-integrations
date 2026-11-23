using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.Ontologies;

/// <summary>
/// The ontologies that extraction validates against. Hosted service only: on
/// the bridge transport each method throws <see cref="NotSupportedException"/>
/// before any request.
/// </summary>
public class OntologyClient
{
    private readonly ITransport _transport;

    internal OntologyClient(ITransport transport) { _transport = transport; }

    /// <summary>The system templates and the workspace's own ontologies.</summary>
    public async Task<List<OntologySummary>> ListAsync(CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<OntologySummary>>("list_ontologies", new(), ct);
        return result ?? new List<OntologySummary>();
    }

    /// <summary>One ontology, system or workspace-owned, with its version history.</summary>
    public async Task<Ontology> GetAsync(string ontologyId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Ontology>("get_ontology", new() { ["ontology_id"] = ontologyId }, ct);
        return result!;
    }

    /// <summary>One revision of an ontology, with its document.</summary>
    public async Task<OntologyVersion> GetVersionAsync(string ontologyId, int revision, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<OntologyVersion>("get_ontology_version",
            new() { ["ontology_id"] = ontologyId, ["revision"] = revision }, ct);
        return result!;
    }

    /// <summary>
    /// The active document and the version it is bound to, which can be older
    /// than the ontology's latest revision.
    /// </summary>
    public async Task<ActiveOntology> GetActiveAsync(CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ActiveOntology>("get_active_ontology", new(), ct);
        return result!;
    }

    /// <summary>Copies a system template into a workspace-owned ontology, and returns its first revision.</summary>
    public Task<OntologyVersion> CloneTemplateAsync(string templateName, CancellationToken ct = default) =>
        VersionAsync("clone_ontology", new() { ["template_name"] = templateName }, ct);

    /// <summary>
    /// Stores <paramref name="schema"/> as a new ontology. NAMS takes its
    /// identity from the schema's <see cref="OntologyDocument.Domain"/>.
    /// </summary>
    /// <param name="validationMode">strict, permissive or review; null leaves NAMS's default.</param>
    /// <param name="message">A commit-style note on the revision.</param>
    public Task<OntologyVersion> CreateAsync(OntologyDocument schema, string? validationMode = null, string? message = null,
        CancellationToken ct = default) =>
        VersionAsync("create_ontology", new()
        {
            ["ontology"] = schema,
            ["validation_mode"] = validationMode,
            ["message"] = message,
        }, ct);

    /// <summary>Stores <paramref name="schema"/> as the next revision of a workspace-owned ontology.</summary>
    /// <param name="validationMode">strict, permissive or review; null leaves NAMS's default.</param>
    /// <param name="message">A commit-style note on the revision.</param>
    public Task<OntologyVersion> UpdateAsync(string ontologyId, OntologyDocument schema, string? validationMode = null,
        string? message = null, CancellationToken ct = default) =>
        VersionAsync("update_ontology", new()
        {
            ["ontology_id"] = ontologyId,
            ["ontology"] = schema,
            ["validation_mode"] = validationMode,
            ["message"] = message,
        }, ct);

    /// <summary>Binds a version: extraction validates against it from now on.</summary>
    public Task<OntologyVersion> ActivateAsync(string versionId, CancellationToken ct = default) =>
        VersionAsync("activate_ontology", new() { ["version_id"] = versionId }, ct);

    /// <summary>Deletes a workspace-owned ontology.</summary>
    public async Task DeleteAsync(string ontologyId, CancellationToken ct = default)
    {
        await _transport.RequestAsync("delete_ontology", new() { ["ontology_id"] = ontologyId }, ct);
    }

    /// <summary>
    /// Converts an Arrows, Neo4j Data Importer, RDF, GraphQL, Cypher, LinkML or
    /// native document into a draft, which NAMS does not store; pass its
    /// <see cref="OntologyImportResult.Document"/> to <see cref="CreateAsync"/>.
    /// Give <paramref name="content"/>, or a <paramref name="url"/> that NAMS
    /// fetches (https only).
    /// </summary>
    /// <param name="format">The converter, such as "arrows"; null lets NAMS detect it.</param>
    /// <exception cref="ValidationException">Neither content nor url is given.</exception>
    public async Task<OntologyImportResult> ImportDocumentAsync(string? content = null, string? url = null,
        string? format = null, CancellationToken ct = default)
    {
        if (string.IsNullOrEmpty(content) && string.IsNullOrEmpty(url))
            throw new ValidationException("ImportDocumentAsync needs content or url.");
        var result = await _transport.RequestAsync<OntologyImportResult>("import_ontology", new()
        {
            ["content"] = content,
            ["url"] = url,
            ["format"] = format,
        }, ct);
        return result!;
    }

    /// <summary>How two revisions of an ontology differ.</summary>
    public async Task<OntologyDiff> DiffAsync(string ontologyId, int fromRevision, int toRevision,
        CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<OntologyDiff>("diff_ontology", new()
        {
            ["ontology_id"] = ontologyId,
            ["from_revision"] = fromRevision,
            ["to_revision"] = toRevision,
        }, ct);
        return result!;
    }

    /// <summary>
    /// Queues a migration that re-labels the entities of the graph, and returns
    /// its job; poll <see cref="GetMigrationAsync"/> for its progress.
    /// </summary>
    /// <param name="dryRun">Only counts the nodes that would change.</param>
    /// <param name="batchSize">The nodes of one transaction; null leaves NAMS's default of 1000.</param>
    /// <param name="dedupByName">Merges same-name entities of one type after the mappings.</param>
    public Task<MigrationJob> MigrateAsync(string ontologyId, string fromVersionId, string toVersionId,
        IReadOnlyList<TypeMapping> typeMappings, bool dryRun = false, int? batchSize = null, bool? dedupByName = null,
        CancellationToken ct = default) =>
        JobAsync("migrate_ontology", new()
        {
            ["ontology_id"] = ontologyId,
            ["spec"] = new MigrationSpec
            {
                FromVersionId = fromVersionId,
                ToVersionId = toVersionId,
                TypeMappings = typeMappings.ToList(),
                DryRun = dryRun,
                BatchSize = batchSize,
                DedupByName = dedupByName,
            },
        }, ct);

    /// <summary>A migration job.</summary>
    public Task<MigrationJob> GetMigrationAsync(string jobId, CancellationToken ct = default) =>
        JobAsync("get_ontology_migration", new() { ["job_id"] = jobId }, ct);

    /// <summary>
    /// The pending types that extraction met under the workspace's active
    /// version, or under any version of <paramref name="ontologyId"/>, the
    /// most often seen first.
    /// </summary>
    /// <param name="ontologyId">The ontology whose every version to list across; null lists the active version.</param>
    /// <exception cref="ValidationException"><paramref name="ontologyId"/> is blank, before any request.</exception>
    public async Task<List<PendingType>> ListPendingTypesAsync(string? ontologyId = null, CancellationToken ct = default)
    {
        // The transport reads an empty id as none, which would list the active version's types instead.
        if (ontologyId is not null && string.IsNullOrWhiteSpace(ontologyId))
            throw new ValidationException("ListPendingTypesAsync: ontologyId must not be blank");
        var result = await _transport.RequestAsync<List<PendingType>>("list_pending_types",
            new() { ["ontology_id"] = ontologyId }, ct);
        return result ?? new List<PendingType>();
    }

    /// <summary>
    /// Maps a pending type to <paramref name="target"/>, an entity type that the
    /// ontology declares: NAMS stores a new revision with the type's label as an
    /// extraction alias of the target, and marks the type mapped. The revision
    /// is not active until <see cref="ActivateAsync"/> binds it. A pending type
    /// that was not met under a version of this ontology throws NAMS's 404 as
    /// <see cref="NotFoundException"/>, a system template
    /// <see cref="ForbiddenException"/>, and a target that the ontology does not
    /// declare <see cref="UnprocessableEntityException"/>.
    /// </summary>
    public Task<OntologyVersion> MapPendingTypeAsync(string ontologyId, string pendingTypeId, string target,
        CancellationToken ct = default) =>
        VersionAsync("map_pending_type", new()
        {
            ["ontology_id"] = ontologyId,
            ["pending_type_id"] = pendingTypeId,
            ["target"] = target,
        }, ct);

    private async Task<OntologyVersion> VersionAsync(string method, Dictionary<string, object?> parameters,
        CancellationToken ct)
    {
        var result = await _transport.RequestAsync<OntologyVersion>(method, parameters, ct);
        return result!;
    }

    private async Task<MigrationJob> JobAsync(string method, Dictionary<string, object?> parameters,
        CancellationToken ct)
    {
        var result = await _transport.RequestAsync<MigrationJob>(method, parameters, ct);
        return result!;
    }
}
