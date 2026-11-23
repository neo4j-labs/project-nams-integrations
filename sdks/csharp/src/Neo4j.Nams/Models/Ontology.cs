using System.Text.Json;
using System.Text.Json.Serialization;

namespace Neo4j.Nams.Models;

/// <summary>A typed property of an entity or relationship type.</summary>
public class PropertyDef
{
    [JsonPropertyName("name")]
    public string Name { get; set; } = "";

    /// <summary>string, datetime, date, float or integer.</summary>
    [JsonPropertyName("type")]
    public string Type { get; set; } = "";

    [JsonPropertyName("required")]
    public bool? Required { get; set; }

    [JsonPropertyName("unique")]
    public bool? Unique { get; set; }

    [JsonPropertyName("enum")]
    public List<string>? Enum { get; set; }

    /// <summary>The workspace's PII action transforms the property's values wherever they flow.</summary>
    [JsonPropertyName("pii")]
    public bool? Pii { get; set; }

    /// <summary>Any JSON value, passed as it is.</summary>
    [JsonPropertyName("default")]
    public JsonElement? Default { get; set; }
}

/// <summary>An entity type, mapped onto a POLE+O type.</summary>
public class EntityTypeDef
{
    [JsonPropertyName("label")]
    public string Label { get; set; } = "";

    /// <summary>PERSON, ORGANIZATION, LOCATION, EVENT or OBJECT.</summary>
    [JsonPropertyName("pole_type")]
    public string PoleType { get; set; } = "";

    [JsonPropertyName("subtype")]
    public string? Subtype { get; set; }

    [JsonPropertyName("description")]
    public string? Description { get; set; }

    [JsonPropertyName("color")]
    public string? Color { get; set; }

    [JsonPropertyName("icon")]
    public string? Icon { get; set; }

    /// <summary>The type's entities are subject to redaction policies.</summary>
    [JsonPropertyName("pii_sensitive")]
    public bool? PiiSensitive { get; set; }

    [JsonPropertyName("properties")]
    public List<PropertyDef> Properties { get; set; } = new();
}

/// <summary>A relationship type between two entity types.</summary>
public class RelationshipDef
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "";

    [JsonPropertyName("source")]
    public string Source { get; set; } = "";

    [JsonPropertyName("target")]
    public string Target { get; set; } = "";

    [JsonPropertyName("description")]
    public string? Description { get; set; }

    [JsonPropertyName("cardinality")]
    public string? Cardinality { get; set; }

    [JsonPropertyName("properties")]
    public List<PropertyDef>? Properties { get; set; }
}

/// <summary>Names an ontology: NAMS takes its identity from <see cref="Id"/> and <see cref="Name"/>.</summary>
public class DomainInfo
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("name")]
    public string Name { get; set; } = "";

    [JsonPropertyName("description")]
    public string? Description { get; set; }

    [JsonPropertyName("tagline")]
    public string? Tagline { get; set; }

    [JsonPropertyName("emoji")]
    public string? Emoji { get; set; }
}

/// <summary>The schema of an ontology.</summary>
public class OntologyDocument
{
    [JsonPropertyName("domain")]
    public DomainInfo? Domain { get; set; }

    [JsonPropertyName("entity_types")]
    public List<EntityTypeDef> EntityTypes { get; set; } = new();

    [JsonPropertyName("relationships")]
    public List<RelationshipDef> Relationships { get; set; } = new();

    /// <summary>An extraction surface form, mapped to a declared entity-type label.</summary>
    [JsonPropertyName("extraction_aliases")]
    public Dictionary<string, string>? ExtractionAliases { get; set; }
}

/// <summary>One system template or workspace-owned ontology.</summary>
public class OntologySummary
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("name")]
    public string Name { get; set; } = "";

    [JsonPropertyName("display_name")]
    public string? DisplayName { get; set; }

    [JsonPropertyName("description")]
    public string? Description { get; set; }

    [JsonPropertyName("emoji")]
    public string? Emoji { get; set; }

    [JsonPropertyName("tagline")]
    public string? Tagline { get; set; }

    [JsonPropertyName("is_active")]
    public bool IsActive { get; set; }

    [JsonPropertyName("is_system")]
    public bool IsSystem { get; set; }

    [JsonPropertyName("current_revision")]
    public int? CurrentRevision { get; set; }
}

/// <summary>One immutable revision of an ontology.</summary>
public class OntologyVersion
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("ontology_id")]
    public string OntologyId { get; set; } = "";

    [JsonPropertyName("revision")]
    public int Revision { get; set; }

    /// <summary>The revision's commit-style note.</summary>
    [JsonPropertyName("message")]
    public string? Message { get; set; }

    [JsonPropertyName("schema_hash")]
    public string? SchemaHash { get; set; }

    /// <summary>strict, permissive or review.</summary>
    [JsonPropertyName("validation_mode")]
    public string ValidationMode { get; set; } = "";

    [JsonPropertyName("created_by")]
    public string? CreatedBy { get; set; }

    [JsonPropertyName("created_at")]
    public string? CreatedAt { get; set; }

    [JsonPropertyName("document")]
    public OntologyDocument? Document { get; set; }
}

/// <summary>An ontology without its versions.</summary>
public class OntologyRecord
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("name")]
    public string Name { get; set; } = "";

    [JsonPropertyName("description")]
    public string? Description { get; set; }

    [JsonPropertyName("is_system")]
    public bool IsSystem { get; set; }

    [JsonPropertyName("workspace_id")]
    public string? WorkspaceId { get; set; }

    [JsonPropertyName("source_sha")]
    public string? SourceSha { get; set; }

    [JsonPropertyName("created_by")]
    public string? CreatedBy { get; set; }

    [JsonPropertyName("created_at")]
    public string? CreatedAt { get; set; }

    /// <summary>Set on a deleted ontology.</summary>
    [JsonPropertyName("deleted_at")]
    public string? DeletedAt { get; set; }
}

/// <summary>An ontology with its version history.</summary>
public class Ontology
{
    [JsonPropertyName("record")]
    public OntologyRecord Record { get; set; } = new();

    [JsonPropertyName("versions")]
    public List<OntologyVersion> Versions { get; set; } = new();
}

/// <summary>
/// The active document and the version it is bound to, which can be older
/// than the ontology's latest revision.
/// </summary>
public class ActiveOntology
{
    /// <summary>The active document; null when NAMS sends no ontology.</summary>
    [JsonPropertyName("document")]
    public OntologyDocument? Document { get; set; }

    [JsonPropertyName("validation_mode")]
    public string? ValidationMode { get; set; }

    [JsonPropertyName("revision")]
    public int? Revision { get; set; }

    [JsonPropertyName("ontology_id")]
    public string? OntologyId { get; set; }

    [JsonPropertyName("version_id")]
    public string? VersionId { get; set; }

    [JsonPropertyName("schema_hash")]
    public string? SchemaHash { get; set; }
}

/// <summary>Where a conversion guessed or dropped something.</summary>
public class ImportWarning
{
    [JsonPropertyName("code")]
    public string? Code { get; set; }

    [JsonPropertyName("message")]
    public string? Message { get; set; }

    [JsonPropertyName("path")]
    public string? Path { get; set; }
}

/// <summary>A draft converted from an external format, which NAMS does not store.</summary>
public class OntologyImportResult
{
    [JsonPropertyName("document")]
    public OntologyDocument? Document { get; set; }

    [JsonPropertyName("warnings")]
    public List<ImportWarning> Warnings { get; set; } = new();

    [JsonPropertyName("detected_format")]
    public string? DetectedFormat { get; set; }

    [JsonPropertyName("suggested_name")]
    public string? SuggestedName { get; set; }
}

/// <summary>The fields of an entity type that changed.</summary>
public class EntityTypeChange
{
    [JsonPropertyName("label")]
    public string Label { get; set; } = "";

    [JsonPropertyName("fields")]
    public List<string> Fields { get; set; } = new();
}

/// <summary>An entity type that was renamed.</summary>
public class TypeRename
{
    [JsonPropertyName("from")]
    public string From { get; set; } = "";

    [JsonPropertyName("to")]
    public string To { get; set; } = "";
}

/// <summary>How the entity types of two revisions differ.</summary>
public class EntityTypeDiff
{
    [JsonPropertyName("added")]
    public List<EntityTypeDef> Added { get; set; } = new();

    [JsonPropertyName("removed")]
    public List<EntityTypeDef> Removed { get; set; } = new();

    [JsonPropertyName("modified")]
    public List<EntityTypeChange> Modified { get; set; } = new();

    [JsonPropertyName("renamed")]
    public List<TypeRename> Renamed { get; set; } = new();
}

/// <summary>How the relationship types of two revisions differ.</summary>
public class RelationshipDiff
{
    [JsonPropertyName("added")]
    public List<RelationshipDef> Added { get; set; } = new();

    [JsonPropertyName("removed")]
    public List<RelationshipDef> Removed { get; set; } = new();
}

/// <summary>A change of validation mode.</summary>
public class ModeChange
{
    [JsonPropertyName("from")]
    public string From { get; set; } = "";

    [JsonPropertyName("to")]
    public string To { get; set; } = "";
}

/// <summary>How two revisions of an ontology differ.</summary>
public class OntologyDiff
{
    [JsonPropertyName("from_revision")]
    public int? FromRevision { get; set; }

    [JsonPropertyName("to_revision")]
    public int? ToRevision { get; set; }

    [JsonPropertyName("entity_types")]
    public EntityTypeDiff EntityTypes { get; set; } = new();

    [JsonPropertyName("relationships")]
    public RelationshipDiff Relationships { get; set; } = new();

    /// <summary>Null when the validation mode did not change.</summary>
    [JsonPropertyName("mode_change")]
    public ModeChange? ModeChange { get; set; }
}

/// <summary>Re-labels the entities of one type as another.</summary>
public class TypeMapping
{
    [JsonPropertyName("from")]
    public string From { get; set; } = "";

    [JsonPropertyName("to")]
    public string To { get; set; } = "";

    /// <summary>"label" (NAMS's default) matches nodes by label; "property" matches them by Entity.type.</summary>
    [JsonPropertyName("match_by")]
    public string? MatchBy { get; set; }

    /// <summary>The POLE base label to add in property mode.</summary>
    [JsonPropertyName("to_pole")]
    public string? ToPole { get; set; }
}

/// <summary>The migration that a job runs.</summary>
public class MigrationSpec
{
    [JsonPropertyName("from_version_id")]
    public string? FromVersionId { get; set; }

    [JsonPropertyName("to_version_id")]
    public string? ToVersionId { get; set; }

    [JsonPropertyName("type_mappings")]
    public List<TypeMapping> TypeMappings { get; set; } = new();

    /// <summary>The nodes of one transaction; null or 0 leaves NAMS's default of 1000.</summary>
    [JsonPropertyName("batch_size")]
    public int? BatchSize { get; set; }

    /// <summary>Only counts the nodes that would change.</summary>
    [JsonPropertyName("dry_run")]
    public bool? DryRun { get; set; }

    /// <summary>Merges same-name entities of one type after the mappings.</summary>
    [JsonPropertyName("dedup_by_name")]
    public bool? DedupByName { get; set; }
}

/// <summary>An asynchronous migration that re-labels entities.</summary>
public class MigrationJob
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("ontology_id")]
    public string? OntologyId { get; set; }

    [JsonPropertyName("workspace_id")]
    public string? WorkspaceId { get; set; }

    [JsonPropertyName("spec")]
    public MigrationSpec? Spec { get; set; }

    /// <summary>pending, running, paused, completed or failed.</summary>
    [JsonPropertyName("status")]
    public string? Status { get; set; }

    [JsonPropertyName("total")]
    public int Total { get; set; }

    [JsonPropertyName("processed")]
    public int Processed { get; set; }

    [JsonPropertyName("errored")]
    public int Errored { get; set; }

    [JsonPropertyName("error_message")]
    public string? ErrorMessage { get; set; }

    [JsonPropertyName("created_by")]
    public string? CreatedBy { get; set; }

    [JsonPropertyName("created_at")]
    public string? CreatedAt { get; set; }

    [JsonPropertyName("updated_at")]
    public string? UpdatedAt { get; set; }

    [JsonPropertyName("started_at")]
    public string? StartedAt { get; set; }

    [JsonPropertyName("completed_at")]
    public string? CompletedAt { get; set; }
}

/// <summary>
/// A type that extraction met and the ontology version did not declare, in
/// the ontology's review queue.
/// </summary>
public class PendingType
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    /// <summary>The type as extraction named it.</summary>
    [JsonPropertyName("label")]
    public string Label { get; set; } = "";

    /// <summary>
    /// pending, review, rejected or mapped, as NAMS names it; a status that
    /// NAMS adds reads as it is.
    /// </summary>
    [JsonPropertyName("status")]
    public string Status { get; set; } = "";

    /// <summary>How many times extraction has met the type.</summary>
    [JsonPropertyName("count")]
    public int Count { get; set; }

    /// <summary>The ontology version that extraction met the type under.</summary>
    [JsonPropertyName("version_id")]
    public string VersionId { get; set; } = "";

    [JsonPropertyName("first_seen_entity_id")]
    public string FirstSeenEntityId { get; set; } = "";

    [JsonPropertyName("first_seen_at")]
    public string FirstSeenAt { get; set; } = "";
}
