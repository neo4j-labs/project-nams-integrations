package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.RestCalls.nullToEmpty;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.ontology.ActiveOntology;
import com.neo4jlabs.nams.ontology.DomainInfo;
import com.neo4jlabs.nams.ontology.EntityTypeChange;
import com.neo4jlabs.nams.ontology.EntityTypeDef;
import com.neo4jlabs.nams.ontology.EntityTypeDiff;
import com.neo4jlabs.nams.ontology.ImportDocument;
import com.neo4jlabs.nams.ontology.ImportWarning;
import com.neo4jlabs.nams.ontology.MigrationJob;
import com.neo4jlabs.nams.ontology.MigrationSpec;
import com.neo4jlabs.nams.ontology.ModeChange;
import com.neo4jlabs.nams.ontology.NewOntologyRevision;
import com.neo4jlabs.nams.ontology.Ontology;
import com.neo4jlabs.nams.ontology.OntologyClient;
import com.neo4jlabs.nams.ontology.OntologyDiff;
import com.neo4jlabs.nams.ontology.OntologyDocument;
import com.neo4jlabs.nams.ontology.OntologyImportResult;
import com.neo4jlabs.nams.ontology.OntologyRecord;
import com.neo4jlabs.nams.ontology.OntologySummary;
import com.neo4jlabs.nams.ontology.OntologyVersion;
import com.neo4jlabs.nams.ontology.PendingType;
import com.neo4jlabs.nams.ontology.PropertyDef;
import com.neo4jlabs.nams.ontology.RelationshipDef;
import com.neo4jlabs.nams.ontology.RelationshipDiff;
import com.neo4jlabs.nams.ontology.TypeMapping;
import com.neo4jlabs.nams.ontology.TypeRename;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Ontologies over the hosted REST API, which names their fields in snake_case. A version carries its schema as
 * JSON text in {@code schema_json}.
 */
final class RestOntologyClient implements OntologyClient {
    private final RestCalls rest;
    private final JsonCodec jsonCodec;

    RestOntologyClient(RestCalls rest, JsonCodec jsonCodec) {
        this.rest = rest;
        this.jsonCodec = jsonCodec;
    }

    @Override
    public CompletableFuture<List<OntologySummary>> list() {
        return rest.get(
                "listOntologies",
                "/ontologies",
                Map.of(),
                SummariesResponse.class,
                response -> nullToEmpty(response.ontologies()).stream()
                        .map(summary ->
                                Objects.requireNonNull(summary, "ontology").summary())
                        .toList());
    }

    @Override
    public CompletableFuture<Ontology> get(String ontologyId) {
        return rest.get(
                "getOntology",
                "/ontologies/{ontologyId}",
                Map.of("ontologyId", ontologyId),
                DetailResponse.class,
                response -> new Ontology(
                        Objects.requireNonNull(response.record(), "record").ontologyRecord(),
                        nullToEmpty(response.versions()).stream()
                                .map(this::version)
                                .toList()));
    }

    @Override
    public CompletableFuture<OntologyVersion> getVersion(String ontologyId, int revision) {
        return rest.get(
                "getOntologyVersion",
                "/ontologies/{ontologyId}/versions/{revision}",
                Map.of("ontologyId", ontologyId, "revision", revision),
                VersionResponse.class,
                response -> {
                    var version = Objects.requireNonNull(response.version(), "version");
                    return version(
                            version,
                            response.ontology() == null
                                    ? schema(version.schemaJson())
                                    : response.ontology().document());
                });
    }

    @Override
    public CompletableFuture<ActiveOntology> getActive() {
        return rest.get("getActiveOntology", "/ontologies/active", Map.of(), ActiveResponse.class, response -> {
            var document =
                    response.ontology() == null ? null : response.ontology().document();
            var version = response.version();
            return version == null
                    ? new ActiveOntology(document, null, null, null, null, null)
                    : new ActiveOntology(
                            document,
                            version.ontologyId(),
                            version.id(),
                            version.revision(),
                            version.validationMode(),
                            version.schemaHash());
        });
    }

    @Override
    public CompletableFuture<OntologyVersion> cloneTemplate(String templateName) {
        return rest.postWithoutBody(
                "cloneOntologyTemplate",
                "/ontologies/{templateName}/clone",
                Map.of("templateName", templateName),
                WireVersion.class,
                this::version);
    }

    @Override
    public CompletableFuture<OntologyVersion> create(NewOntologyRevision revision) {
        return rest.post(
                "createOntology",
                "/ontologies",
                Map.of(),
                RevisionRequest.of(revision),
                WireVersion.class,
                this::version);
    }

    @Override
    public CompletableFuture<OntologyVersion> update(String ontologyId, NewOntologyRevision revision) {
        return rest.put(
                "updateOntology",
                "/ontologies/{ontologyId}",
                Map.of("ontologyId", ontologyId),
                RevisionRequest.of(revision),
                WireVersion.class,
                this::version);
    }

    @Override
    public CompletableFuture<OntologyVersion> activate(String versionId) {
        return rest.post(
                "activateOntology",
                "/ontologies/active",
                Map.of(),
                new ActivateRequest(versionId),
                WireVersion.class,
                this::version);
    }

    @Override
    public CompletableFuture<Void> delete(String ontologyId) {
        return rest.delete(
                "deleteOntology", "/ontologies/{ontologyId}", Map.of("ontologyId", ontologyId), null, ignored -> null);
    }

    @Override
    public CompletableFuture<OntologyImportResult> importDocument(ImportDocument document) {
        return rest.post(
                "importOntologyDocument",
                "/ontologies/import",
                Map.of(),
                new ImportRequest(document.content(), document.url(), document.format()),
                ImportResponse.class,
                response -> new OntologyImportResult(
                        response.ontology() == null ? null : response.ontology().document(),
                        nullToEmpty(response.warnings()).stream()
                                .map(w -> new ImportWarning(w.code(), w.message(), w.path()))
                                .toList(),
                        response.detectedFormat(),
                        response.suggestedName()));
    }

    @Override
    public CompletableFuture<OntologyDiff> diff(String ontologyId, int fromRevision, int toRevision) {
        return rest.get(
                "diffOntology",
                "/ontologies/{ontologyId}/diff?from={from}&to={to}",
                Map.of("ontologyId", ontologyId, "from", fromRevision, "to", toRevision),
                DiffResponse.class,
                DiffResponse::diff);
    }

    @Override
    public CompletableFuture<MigrationJob> migrate(String ontologyId, MigrationSpec spec) {
        return rest.post(
                "migrateOntology",
                "/ontologies/{ontologyId}/migrate",
                Map.of("ontologyId", ontologyId),
                new MigrateRequest(WireSpec.of(spec)),
                WireJob.class,
                WireJob::job);
    }

    @Override
    public CompletableFuture<MigrationJob> getMigration(String jobId) {
        return rest.get(
                "getOntologyMigration",
                "/ontologies/migrations/{jobId}",
                Map.of("jobId", jobId),
                WireJob.class,
                WireJob::job);
    }

    @Override
    public CompletableFuture<List<PendingType>> listPendingTypes() {
        return rest.get(
                "listPendingTypes",
                "/ontologies/pending-types",
                Map.of(),
                PendingTypesResponse.class,
                PendingTypesResponse::read);
    }

    @Override
    public CompletableFuture<List<PendingType>> listPendingTypes(String ontologyId) {
        requireNotBlankOntologyId(ontologyId);
        return rest.get(
                "listPendingTypes",
                "/ontologies/{ontologyId}/pending-types",
                Map.of("ontologyId", ontologyId),
                PendingTypesResponse.class,
                PendingTypesResponse::read);
    }

    @Override
    public CompletableFuture<OntologyVersion> mapPendingType(String ontologyId, String pendingTypeId, String target) {
        return rest.post(
                "mapPendingType",
                "/ontologies/{ontologyId}/pending-types/{pendingTypeId}/map",
                Map.of("ontologyId", ontologyId, "pendingTypeId", pendingTypeId),
                new MapPendingTypeRequest(target),
                WireVersion.class,
                this::version);
    }

    static void requireNotBlankOntologyId(String ontologyId) {
        if (ontologyId != null && ontologyId.isBlank()) {
            throw new IllegalArgumentException("ontologyId must not be blank");
        }
    }

    private OntologyVersion version(WireVersion version) {
        return version(version, schema(version.schemaJson()));
    }

    private static OntologyVersion version(WireVersion version, OntologyDocument document) {
        return new OntologyVersion(
                version.id(),
                version.ontologyId(),
                Objects.requireNonNull(version.revision(), "revision"),
                version.validationMode(),
                document,
                version.schemaHash(),
                version.createdBy(),
                version.createdAt(),
                version.message());
    }

    /** The schema of a version's {@code schema_json}, or null when it is not a JSON document. */
    private OntologyDocument schema(String schemaJson) {
        if (schemaJson == null) {
            return null;
        }
        try {
            var document = jsonCodec.decode(schemaJson.getBytes(StandardCharsets.UTF_8), WireDocument.class);
            return document == null ? null : document.document();
        } catch (JsonCodecException notADocument) {
            return null;
        }
    }

    private static <T> List<T> emptyToNull(List<T> values) {
        return values.isEmpty() ? null : values;
    }

    private static Boolean trueOrNull(boolean value) {
        return value ? Boolean.TRUE : null;
    }

    private record RevisionRequest(
            WireDocument ontology,
            @JsonProperty("validation_mode") String validationMode,
            String message) {
        static RevisionRequest of(NewOntologyRevision revision) {
            return new RevisionRequest(
                    WireDocument.of(revision.schema()), revision.validationMode(), revision.message());
        }
    }

    private record MapPendingTypeRequest(String target) {}

    private record PendingTypesResponse(
            @JsonProperty("pending_types") List<WirePendingType> pendingTypes) {
        List<PendingType> read() {
            return nullToEmpty(pendingTypes).stream()
                    .map(pending ->
                            Objects.requireNonNull(pending, "pending type").pendingType())
                    .toList();
        }
    }

    private record WirePendingType(
            String id,
            String label,
            String status,
            Long count,
            @JsonProperty("version_id") String versionId,
            @JsonProperty("first_seen_entity_id") String firstSeenEntityId,
            @JsonProperty("first_seen_at") String firstSeenAt) {
        PendingType pendingType() {
            return new PendingType(
                    id, label, status, count == null ? 0 : count, versionId, firstSeenEntityId, firstSeenAt);
        }
    }

    private record ActivateRequest(
            @JsonProperty("version_id") String versionId) {}

    private record ImportRequest(String content, String url, String format) {}

    private record MigrateRequest(WireSpec spec) {}

    private record SummariesResponse(List<WireSummary> ontologies) {}

    private record WireSummary(
            String id,
            String name,
            @JsonProperty("display_name") String displayName,
            String description,
            String emoji,
            String tagline,
            @JsonProperty("is_system") Boolean isSystem,
            @JsonProperty("current_revision") Integer currentRevision,
            @JsonProperty("is_active") Boolean isActive) {
        OntologySummary summary() {
            return new OntologySummary(
                    id,
                    name,
                    displayName,
                    description,
                    emoji,
                    tagline,
                    Boolean.TRUE.equals(isSystem),
                    currentRevision,
                    Boolean.TRUE.equals(isActive));
        }
    }

    private record DetailResponse(WireRecord record, List<WireVersion> versions) {}

    private record WireRecord(
            String id,
            String name,
            String description,
            @JsonProperty("workspace_id") String workspaceId,
            @JsonProperty("is_system") Boolean isSystem,
            @JsonProperty("source_sha") String sourceSha,
            @JsonProperty("created_by") String createdBy,
            @JsonProperty("created_at") String createdAt,
            @JsonProperty("deleted_at") String deletedAt) {
        OntologyRecord ontologyRecord() {
            return new OntologyRecord(
                    id,
                    name,
                    description,
                    workspaceId,
                    Boolean.TRUE.equals(isSystem),
                    sourceSha,
                    createdBy,
                    createdAt,
                    deletedAt);
        }
    }

    private record WireVersion(
            String id,
            @JsonProperty("ontology_id") String ontologyId,
            Integer revision,
            String message,
            @JsonProperty("schema_hash") String schemaHash,
            @JsonProperty("schema_json") String schemaJson,
            @JsonProperty("validation_mode") String validationMode,
            @JsonProperty("created_by") String createdBy,
            @JsonProperty("created_at") String createdAt) {}

    private record ActiveResponse(WireDocument ontology, WireVersion version) {}

    private record VersionResponse(WireVersion version, WireDocument ontology) {}

    private record ImportResponse(
            @JsonProperty("detected_format") String detectedFormat,
            @JsonProperty("suggested_name") String suggestedName,
            WireDocument ontology,
            List<WireWarning> warnings) {}

    private record WireWarning(String code, String message, String path) {}

    private record WireDocument(
            WireDomain domain,
            @JsonProperty("entity_types") List<WireEntityType> entityTypes,
            List<WireRelationship> relationships,
            @JsonProperty("extraction_aliases") Map<String, String> extractionAliases) {
        static WireDocument of(OntologyDocument document) {
            return new WireDocument(
                    document.domain() == null ? null : WireDomain.of(document.domain()),
                    document.entityTypes().stream().map(WireEntityType::of).toList(),
                    document.relationships().stream().map(WireRelationship::of).toList(),
                    document.extractionAliases().isEmpty() ? null : document.extractionAliases());
        }

        OntologyDocument document() {
            return new OntologyDocument(
                    domain == null ? null : domain.domainInfo(),
                    nullToEmpty(entityTypes).stream()
                            .map(WireEntityType::entityType)
                            .toList(),
                    nullToEmpty(relationships).stream()
                            .map(WireRelationship::relationship)
                            .toList(),
                    extractionAliases);
        }
    }

    private record WireDomain(String id, String name, String description, String tagline, String emoji) {
        static WireDomain of(DomainInfo domain) {
            return new WireDomain(domain.id(), domain.name(), domain.description(), domain.tagline(), domain.emoji());
        }

        DomainInfo domainInfo() {
            return new DomainInfo(id, name, description, tagline, emoji);
        }
    }

    private record WireEntityType(
            String label,
            @JsonProperty("pole_type") String poleType,
            String subtype,
            String description,
            String color,
            String icon,
            @JsonProperty("pii_sensitive") Boolean piiSensitive,
            List<WireProperty> properties) {
        static WireEntityType of(EntityTypeDef type) {
            return new WireEntityType(
                    type.label(),
                    type.poleType(),
                    type.subtype(),
                    type.description(),
                    type.color(),
                    type.icon(),
                    trueOrNull(type.piiSensitive()),
                    emptyToNull(type.properties().stream().map(WireProperty::of).toList()));
        }

        EntityTypeDef entityType() {
            return new EntityTypeDef(
                    label,
                    poleType,
                    subtype,
                    description,
                    color,
                    icon,
                    Boolean.TRUE.equals(piiSensitive),
                    nullToEmpty(properties).stream().map(WireProperty::property).toList());
        }
    }

    private record WireRelationship(
            String type,
            String source,
            String target,
            String description,
            String cardinality,
            List<WireProperty> properties) {
        static WireRelationship of(RelationshipDef relationship) {
            return new WireRelationship(
                    relationship.type(),
                    relationship.source(),
                    relationship.target(),
                    relationship.description(),
                    relationship.cardinality(),
                    emptyToNull(relationship.properties().stream()
                            .map(WireProperty::of)
                            .toList()));
        }

        RelationshipDef relationship() {
            return new RelationshipDef(
                    type,
                    source,
                    target,
                    description,
                    cardinality,
                    nullToEmpty(properties).stream().map(WireProperty::property).toList());
        }
    }

    private record WireProperty(
            String name,
            String type,
            Boolean required,
            Boolean unique,
            @JsonProperty("enum") List<String> enumValues,
            Boolean pii,
            @JsonProperty("default") Object defaultValue) {
        static WireProperty of(PropertyDef property) {
            return new WireProperty(
                    property.name(),
                    property.type(),
                    trueOrNull(property.required()),
                    trueOrNull(property.unique()),
                    emptyToNull(property.enumValues()),
                    trueOrNull(property.pii()),
                    property.defaultValue());
        }

        PropertyDef property() {
            return new PropertyDef(
                    name,
                    type,
                    Boolean.TRUE.equals(required),
                    Boolean.TRUE.equals(unique),
                    enumValues,
                    Boolean.TRUE.equals(pii),
                    defaultValue);
        }
    }

    private record DiffResponse(
            @JsonProperty("from_revision") Integer fromRevision,
            @JsonProperty("to_revision") Integer toRevision,
            @JsonProperty("entity_types") WireEntityTypeDiff entityTypes,
            WireRelationshipDiff relationships,
            @JsonProperty("mode_change") WireFromTo modeChange) {
        OntologyDiff diff() {
            var types = entityTypes == null ? new WireEntityTypeDiff(null, null, null, null) : entityTypes;
            var related = relationships == null ? new WireRelationshipDiff(null, null) : relationships;
            return new OntologyDiff(
                    fromRevision,
                    toRevision,
                    new EntityTypeDiff(
                            nullToEmpty(types.added()).stream()
                                    .map(WireEntityType::entityType)
                                    .toList(),
                            nullToEmpty(types.removed()).stream()
                                    .map(WireEntityType::entityType)
                                    .toList(),
                            nullToEmpty(types.modified()).stream()
                                    .map(change -> new EntityTypeChange(change.label(), change.fields()))
                                    .toList(),
                            nullToEmpty(types.renamed()).stream()
                                    .map(rename -> new TypeRename(rename.from(), rename.to()))
                                    .toList()),
                    new RelationshipDiff(
                            nullToEmpty(related.added()).stream()
                                    .map(WireRelationship::relationship)
                                    .toList(),
                            nullToEmpty(related.removed()).stream()
                                    .map(WireRelationship::relationship)
                                    .toList()),
                    modeChange == null ? null : new ModeChange(modeChange.from(), modeChange.to()));
        }
    }

    private record WireEntityTypeDiff(
            List<WireEntityType> added,
            List<WireEntityType> removed,
            List<WireChange> modified,
            List<WireFromTo> renamed) {}

    private record WireChange(String label, List<String> fields) {}

    private record WireFromTo(String from, String to) {}

    private record WireRelationshipDiff(List<WireRelationship> added, List<WireRelationship> removed) {}

    private record WireSpec(
            @JsonProperty("from_version_id") String fromVersionId,
            @JsonProperty("to_version_id") String toVersionId,
            @JsonProperty("type_mappings") List<WireTypeMapping> typeMappings,
            @JsonProperty("batch_size") Integer batchSize,
            @JsonProperty("dry_run") Boolean dryRun,
            @JsonProperty("dedup_by_name") Boolean dedupByName) {
        static WireSpec of(MigrationSpec spec) {
            return new WireSpec(
                    spec.fromVersionId(),
                    spec.toVersionId(),
                    spec.typeMappings().stream().map(WireTypeMapping::of).toList(),
                    spec.batchSize(),
                    spec.dryRun(),
                    trueOrNull(spec.dedupByName()));
        }

        MigrationSpec spec() {
            return new MigrationSpec(
                    fromVersionId,
                    toVersionId,
                    nullToEmpty(typeMappings).stream()
                            .map(WireTypeMapping::typeMapping)
                            .toList(),
                    Boolean.TRUE.equals(dryRun),
                    batchSize,
                    Boolean.TRUE.equals(dedupByName));
        }
    }

    private record WireTypeMapping(
            String from,
            String to,
            @JsonProperty("match_by") String matchBy,
            @JsonProperty("to_pole") String toPole) {
        static WireTypeMapping of(TypeMapping mapping) {
            return new WireTypeMapping(mapping.from(), mapping.to(), mapping.matchBy(), mapping.toPole());
        }

        TypeMapping typeMapping() {
            return new TypeMapping(from, to, matchBy, toPole);
        }
    }

    private record WireJob(
            String id,
            @JsonProperty("ontology_id") String ontologyId,
            @JsonProperty("workspace_id") String workspaceId,
            WireSpec spec,
            String status,
            Long total,
            Long processed,
            Long errored,
            @JsonProperty("error_message") String errorMessage,
            @JsonProperty("created_by") String createdBy,
            @JsonProperty("created_at") String createdAt,
            @JsonProperty("updated_at") String updatedAt,
            @JsonProperty("started_at") String startedAt,
            @JsonProperty("completed_at") String completedAt) {
        MigrationJob job() {
            return new MigrationJob(
                    id,
                    ontologyId,
                    workspaceId,
                    spec == null ? null : spec.spec(),
                    status,
                    total == null ? 0 : total,
                    processed == null ? 0 : processed,
                    errored == null ? 0 : errored,
                    errorMessage,
                    createdBy,
                    createdAt,
                    updatedAt,
                    startedAt,
                    completedAt);
        }
    }
}
