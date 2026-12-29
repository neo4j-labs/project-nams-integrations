package com.neo4jlabs.nams.contract;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.request;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.auth.AccessTokenPair;
import com.neo4jlabs.nams.auth.ApiKey;
import com.neo4jlabs.nams.auth.ApiKeyCategory;
import com.neo4jlabs.nams.auth.NewApiKey;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ConversationContext;
import com.neo4jlabs.nams.conversation.ConversationHistory;
import com.neo4jlabs.nams.conversation.ConversationPage;
import com.neo4jlabs.nams.conversation.ConversationPurge;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ExtractionState;
import com.neo4jlabs.nams.conversation.ExtractionStatus;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageExtractionStatus;
import com.neo4jlabs.nams.conversation.MessageRole;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.conversation.Observation;
import com.neo4jlabs.nams.conversation.PurgeCounts;
import com.neo4jlabs.nams.conversation.Reflection;
import com.neo4jlabs.nams.entity.BulkEntitiesResult;
import com.neo4jlabs.nams.entity.BulkEntityOutcome;
import com.neo4jlabs.nams.entity.BulkRelationshipOutcome;
import com.neo4jlabs.nams.entity.BulkRelationshipsResult;
import com.neo4jlabs.nams.entity.Entity;
import com.neo4jlabs.nams.entity.EntityFeedbackResult;
import com.neo4jlabs.nams.entity.EntityGraph;
import com.neo4jlabs.nams.entity.EntityGraphEdge;
import com.neo4jlabs.nams.entity.EntityGraphNode;
import com.neo4jlabs.nams.entity.EntityHistory;
import com.neo4jlabs.nams.entity.EntityLookup;
import com.neo4jlabs.nams.entity.EntityMergeResult;
import com.neo4jlabs.nams.entity.EntityPage;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.entity.EntitySort;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.entity.ExpandedEdge;
import com.neo4jlabs.nams.entity.ExpandedGraph;
import com.neo4jlabs.nams.entity.ExpandedNode;
import com.neo4jlabs.nams.entity.GetEntityGraph;
import com.neo4jlabs.nams.entity.GraphExpansion;
import com.neo4jlabs.nams.entity.ListEntities;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.entity.NewRelationship;
import com.neo4jlabs.nams.entity.RelatedEntity;
import com.neo4jlabs.nams.entity.RelatedEntityList;
import com.neo4jlabs.nams.entity.RelatedEntityLookup;
import com.neo4jlabs.nams.entity.Relationship;
import com.neo4jlabs.nams.entity.SortOrder;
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
import com.neo4jlabs.nams.query.CypherResult;
import com.neo4jlabs.nams.reasoning.AgentStep;
import com.neo4jlabs.nams.reasoning.AgentStepExplanation;
import com.neo4jlabs.nams.reasoning.ConversationTrace;
import com.neo4jlabs.nams.reasoning.EntityProvenance;
import com.neo4jlabs.nams.reasoning.ListTraces;
import com.neo4jlabs.nams.reasoning.NewAgentStep;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import com.neo4jlabs.nams.reasoning.NewReasoningTrace;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.reasoning.ReasoningStep;
import com.neo4jlabs.nams.reasoning.ReasoningTrace;
import com.neo4jlabs.nams.reasoning.StepMatch;
import com.neo4jlabs.nams.reasoning.StepSearch;
import com.neo4jlabs.nams.reasoning.ToolCall;
import com.neo4jlabs.nams.reasoning.ToolCallStatus;
import com.neo4jlabs.nams.reasoning.ToolStats;
import com.neo4jlabs.nams.reasoning.TraceCompletion;
import com.neo4jlabs.nams.reasoning.TracePage;
import com.neo4jlabs.nams.reasoning.TraceSearch;
import com.neo4jlabs.nams.review.DecideReview;
import com.neo4jlabs.nams.review.ListReviews;
import com.neo4jlabs.nams.review.ReopenedReview;
import com.neo4jlabs.nams.review.ReviewAction;
import com.neo4jlabs.nams.review.ReviewBand;
import com.neo4jlabs.nams.review.ReviewConfidenceBucket;
import com.neo4jlabs.nams.review.ReviewCounts;
import com.neo4jlabs.nams.review.ReviewDecision;
import com.neo4jlabs.nams.review.ReviewListStatus;
import com.neo4jlabs.nams.review.ReviewPage;
import com.neo4jlabs.nams.review.ReviewPair;
import com.neo4jlabs.nams.review.ReviewStats;
import com.neo4jlabs.nams.review.ReviewTypeConflict;
import com.neo4jlabs.nams.skill.GenerateSkill;
import com.neo4jlabs.nams.skill.GenerateSkillResult;
import com.neo4jlabs.nams.skill.SkillEditOp;
import com.neo4jlabs.nams.skill.SkillEditPreview;
import com.neo4jlabs.nams.skill.SkillProcedureFormat;
import com.neo4jlabs.nams.skill.SkillReviewDecision;
import com.neo4jlabs.nams.skill.SkillRun;
import com.neo4jlabs.nams.skill.SkillScope;
import com.neo4jlabs.nams.skill.SkillSummary;
import com.neo4jlabs.nams.testsupport.OpenApiContract;
import com.neo4jlabs.nams.user.UserMemoryCounts;
import com.neo4jlabs.nams.user.UserMemoryDeletion;
import com.neo4jlabs.nams.workspace.ConnectionTestResult;
import com.neo4jlabs.nams.workspace.DatabaseConfig;
import com.neo4jlabs.nams.workspace.DatabaseConnection;
import com.neo4jlabs.nams.workspace.DatabaseConnections;
import com.neo4jlabs.nams.workspace.DatabaseMode;
import com.neo4jlabs.nams.workspace.DatabaseSwitch;
import com.neo4jlabs.nams.workspace.ExternalDatabase;
import com.neo4jlabs.nams.workspace.InviteRole;
import com.neo4jlabs.nams.workspace.MemberInvite;
import com.neo4jlabs.nams.workspace.NewInvitation;
import com.neo4jlabs.nams.workspace.NewWorkspace;
import com.neo4jlabs.nams.workspace.ProvisionResult;
import com.neo4jlabs.nams.workspace.RelationsConfig;
import com.neo4jlabs.nams.workspace.ResolutionConfig;
import com.neo4jlabs.nams.workspace.Workspace;
import com.neo4jlabs.nams.workspace.WorkspaceArchive;
import com.neo4jlabs.nams.workspace.WorkspaceInvitation;
import com.neo4jlabs.nams.workspace.WorkspaceMember;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowingConsumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * One contract test per method that {@code contract/coverage.json} maps for Java: the method is called
 * through the REST transport against a local stub, the captured request must be the manifest's operation
 * and match the pinned spec, and the operation's fixture must match the spec and be mapped by the client.
 */
class PinnedContractTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static UUID id(int n) {
        return UUID.fromString(String.format("3f2b8c1e-5d4a-4e7b-9c6f-0000000000%02d", n));
    }

    private static final UUID CONV = id(1);
    private static final UUID MSG1 = id(2);
    private static final UUID MSG2 = id(3);
    private static final UUID ENT1 = id(11);
    private static final UUID ENT2 = id(12);
    private static final UUID ENT3 = id(13);
    private static final UUID STEP = id(21);
    private static final UUID TOOL = id(22);
    private static final UUID TRACE = id(23);
    private static final UUID TOOL2 = id(24);
    private static final UUID OBS = id(31);
    private static final UUID REFL = id(32);
    private static final UUID REFL0 = id(33);
    private static final UUID ENT4 = id(14);
    private static final UUID REL = id(61);
    private static final UUID REL2 = id(62);
    private static final UUID ENT15 = id(15);
    private static final UUID ENT16 = id(16);
    private static final UUID REL3 = id(63);
    private static final String KEY = id(41).toString();
    private static final String WS = id(71).toString();
    private static final String ONT = id(51).toString();
    private static final String VER = id(52).toString();
    private static final String JOB = id(53).toString();
    private static final String VER0 = id(54).toString();
    private static final String VER3 = id(55).toString();
    private static final String RUN = "run-" + id(81);
    private static final String SKILL = "sk-" + RUN;
    private static final String SKILL_VERSION = "sv-" + RUN;
    private static final String WS2 = id(72).toString();
    private static final String INV = id(91).toString();
    private static final String INV2 = id(92).toString();
    private static final String ALICE = "auth0|65f1c2d4e5f6a7b8c9d0e1f1";
    /** The pairId that NAMS computes for the pair ENT4 → ENT1. */
    private static final String PAIR = "f7c863dea2d47dfe";

    private static final String IVY = "auth0|65f1c2d4e5f6a7b8c9d0e1f2";
    private static final Instant T1 = Instant.parse("2026-08-26T09:15:30Z");
    private static final Instant T2 = Instant.parse("2026-08-26T09:16:00Z");
    private static final String CURSOR = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI3VDEwOjAwOjAwWiJ9";
    private static final String NEXT_CURSOR = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI2VDA5OjE2OjAwWiJ9";
    /** The cursor of the entity page before the fixture's. */
    private static final String ENTITY_CURSOR =
            "eyJ2IjoiQWRhIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTAifQ";
    /** The cursor that NAMS computes for the last entity of the fixture's page. */
    private static final String NEXT_ENTITY_CURSOR =
            "eyJ2IjoiQm9iIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTUifQ";

    /** User data that the client sends, and that NAMS returns, with its keys as written. */
    private static final Map<String, String> SENT_METADATA = Map.of("trip_id", "t-1");

    private static final Map<String, String> RETURNED_METADATA = Map.of("sourceApp", "docs");

    private static final Map<String, Double> SENT_METRICS = Map.of("latency_ms", 820.5, "tokens", 1200.0);

    private static final Map<String, String> SENT_PROPERTIES = Map.of("home_town", "Bern");

    /** The travel ontology of the ontology fixtures. */
    private static final OntologyDocument TRAVEL = new OntologyDocument(
            new DomainInfo("travel", "Travel", "Trips and places", "Go places", "plane"),
            List.of(
                    new EntityTypeDef(
                            "Hotel",
                            "LOCATION",
                            "Lodging",
                            "A place to stay",
                            "#1f77b4",
                            "hotel",
                            false,
                            List.of(new PropertyDef(
                                    "rating",
                                    "string",
                                    true,
                                    false,
                                    List.of("budget", "standard", "luxury"),
                                    false,
                                    "standard"))),
                    new EntityTypeDef(
                            "Guest",
                            "PERSON",
                            null,
                            null,
                            null,
                            null,
                            true,
                            List.of(new PropertyDef("email", "string", false, true, List.of(), true, null)))),
            List.of(new RelationshipDef(
                    "STAYED_AT",
                    "Guest",
                    "Hotel",
                    "A guest's stay",
                    "many_to_many",
                    List.of(new PropertyDef("since", "date")))),
            Map.of("inn", "Hotel", "guesthouse", "Hotel"));

    private static OntologyVersion travelVersion(int revision) {
        return new OntologyVersion(
                VER, ONT, revision, "strict", TRAVEL, "sha256:1f2e", "alice", T1.toString(), "Add Guest");
    }

    /** The pending types of the pending-type fixtures, the most often seen first. */
    private static final PendingType LODGE = new PendingType(
            "pt_5e0c2a91d4b7", "Lodge", "rejected", 3, VER, ENT1.toString(), "2026-08-26T09:15:30.482Z");

    private static final PendingType HOSTEL = new PendingType(
            "pt_1c9e4f7a2b6d", "Hostel", "mapped", 2, VER0, ENT3.toString(), "2026-08-25T17:02:11.904Z");

    private static final PendingType CONCIERGE = new PendingType(
            "pt_8b3f6d1e0a2c", "Concierge", "rejected", 1, VER, ENT2.toString(), "2026-08-26T09:16:00.107Z");

    private static final PendingType PORTER = new PendingType(
            "pt_e47a0d3c9b1f", "Porter", "pending", 1, VER0, ENT4.toString(), "2026-08-25T17:05:42.319Z");

    private static final MigrationSpec MIGRATION_SPEC = new MigrationSpec(
            VER0, VER, List.of(new TypeMapping("Lodging", "Hotel", "property", "Location")), true, 500, true);

    private static JsonNode json(String text) {
        try {
            return JSON.readTree(text);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static JsonNode fixtureJson(String operation) {
        try {
            return JSON.readTree(OpenApiContract.fixture(operation).body());
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** The travel ontology as the client sends it: NAMS reads an absent flag as false. */
    private static JsonNode travelSent() {
        var travel = fixtureJson("GET /v1/ontologies/active").get("ontology").deepCopy();
        var hotel = (ObjectNode) travel.get("entity_types").get(0);
        hotel.remove("pii_sensitive");
        var rating = (ObjectNode) hotel.get("properties").get(0);
        rating.remove("unique");
        rating.remove("pii");
        return travel;
    }

    private static JsonNode revisionSent() {
        return JSON.createObjectNode()
                .put("message", "Add Guest")
                .put("validation_mode", "strict")
                .set("ontology", travelSent());
    }

    /** Relation types are user data: their keys go to NAMS and come back as written. */
    private static final Map<String, String> RELATION_DESCRIPTIONS =
            Map.of("WORKS_AT", "Employment, current or past", "located-in", "Kept as written");

    private static final ExternalDatabase EXTERNAL =
            new ExternalDatabase("neo4j+s://db.example.com", "nams", "external-password", "memory");

    private static ResolutionConfig resolution(double review, boolean corefMerge, int vectorOverfetch) {
        return new ResolutionConfig(true, 0.92, review, 0.6, 0.4, 0.5, 0.55, 25, true, corefMerge, vectorOverfetch);
    }

    private static WorkspaceInvitation invitation(String workspaceId, String workspaceName, String status) {
        return new WorkspaceInvitation(
                INV,
                workspaceId,
                workspaceName,
                "ivy@example.com",
                null,
                "developer",
                status,
                ALICE,
                "Alice",
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-23T12:00:00Z"));
    }

    private record Case(
            Function<MemoryClient, CompletableFuture<?>> call,
            Consumer<Object> maps,
            Consumer<JsonNode> sent,
            Map<String, String> query,
            String path) {
        static Case of(Function<MemoryClient, CompletableFuture<?>> call, ThrowingConsumer<Object> maps) {
            return new Case(call, maps, null, null, null);
        }

        Case sent(Consumer<JsonNode> check) {
            return new Case(call, maps, check, query, path);
        }

        /** The query that the first request must carry, beyond the spec. */
        Case query(Map<String, String> expected) {
            return new Case(call, maps, sent, expected, path);
        }

        /** The path of the first request, where the spec cannot tell its parameters apart. */
        Case path(String expected) {
            return new Case(call, maps, sent, query, expected);
        }
    }

    private static <T> T as(Object value, Class<T> type) {
        return type.cast(value);
    }

    private static <E> List<E> listOf(Object value, Class<E> element) {
        return ((List<?>) value).stream().map(element::cast).toList();
    }

    private static <E> Optional<E> optionalOf(Object value, Class<E> element) {
        return ((Optional<?>) value).map(element::cast);
    }

    /** Reads a record component that the client type may not have yet. */
    private static Object component(Object record, String name) throws Exception {
        var accessor = java.util.Arrays.stream(record.getClass().getRecordComponents())
                .filter(c -> c.getName().equals(name))
                .findFirst();
        assertThat(accessor)
                .as("%s has no component %s", record.getClass().getSimpleName(), name)
                .isPresent();
        return accessor.get().getAccessor().invoke(record);
    }

    private static final Map<String, Case> CASES = Map.ofEntries(
            Map.entry(
                    "clearAllData",
                    Case.of(MemoryClient::clearAllData, r -> assertThat(r).isNull())),

            // Short-term memory
            Map.entry(
                    "shortTerm().addMessage",
                    Case.of(
                                    c -> c.shortTerm()
                                            .addMessage(
                                                    CONV,
                                                    new NewMessage(
                                                            MessageRole.USER, "Find hotels in Zermatt", SENT_METADATA)),
                                    r -> {
                                        Message m = as(r, Message.class);
                                        assertThat(List.of(m.id(), m.role(), m.content()))
                                                .containsExactly(MSG1, MessageRole.USER, "Find hotels in Zermatt");
                                        assertThat(m.metadata()).isEqualTo(RETURNED_METADATA);
                                    })
                            .sent(body -> assertThat((Object) JSON.convertValue(body.get("metadata"), Map.class))
                                    .isEqualTo(SENT_METADATA))),
            Map.entry(
                    "shortTerm().getConversation",
                    Case.of(c -> c.shortTerm().getConversation(CONV, 2), r -> {
                                ConversationHistory h = as(r, ConversationHistory.class);
                                assertThat(h.messages()).extracting(Message::id).containsExactly(MSG1, MSG2);
                                assertThat(h.messages().get(0).metadata()).isEqualTo(RETURNED_METADATA);
                                assertThat(h.truncated()).isTrue();
                            })
                            .query(Map.of("limit", "2"))),
            Map.entry(
                    "shortTerm().searchMessages (POST /v1/conversations/{id}/search)",
                    Case.of(c -> c.shortTerm().searchMessages(new MessageSearch("hotels", CONV, 5, 0.5, null)), r -> {
                        List<Message> messages = listOf(r, Message.class);
                        assertThat(messages.get(0).id()).isEqualTo(MSG1);
                        assertThat(messages.get(0).metadata()).isEqualTo(RETURNED_METADATA);
                    })),
            Map.entry(
                    "shortTerm().searchMessages (POST /v1/messages/search)",
                    Case.of(
                                    c -> c.shortTerm()
                                            .searchMessages(new MessageSearch("hotels", null, 5, null, "alice")),
                                    r -> {
                                        List<Message> messages = listOf(r, Message.class);
                                        assertThat(messages.get(0).id()).isEqualTo(MSG1);
                                        assertThat(messages.get(0).metadata()).isEqualTo(RETURNED_METADATA);
                                    })
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("query", "hotels")
                                            .put("limit", 5)
                                            .put("userId", "alice")))),
            Map.entry(
                    "shortTerm().createConversation",
                    Case.of(
                                    c -> c.shortTerm()
                                            .createConversation(new CreateConversation("alice", SENT_METADATA)),
                                    r -> {
                                        Conversation conv = as(r, Conversation.class);
                                        assertThat(conv.id()).isEqualTo(CONV);
                                        assertThat(conv.userId()).contains("alice");
                                        assertThat(conv.metadata()).isEqualTo(RETURNED_METADATA);
                                    })
                            .sent(body -> assertThat((Object) JSON.convertValue(body.get("metadata"), Map.class))
                                    .isEqualTo(SENT_METADATA))),
            Map.entry(
                    "shortTerm().listConversations",
                    Case.of(c -> c.shortTerm().listConversations(new ListConversations(1, "alice", CURSOR)), r -> {
                                ConversationPage page = as(r, ConversationPage.class);
                                var conv = page.conversations().get(0);
                                assertThat(conv.id()).isEqualTo(CONV);
                                assertThat(conv.title()).contains("Trip to Zermatt");
                                assertThat(conv.messageCount()).contains(2L);
                                assertThat(conv.metadata()).isEqualTo(RETURNED_METADATA);
                                assertThat(page.getNextCursor()).contains(NEXT_CURSOR);
                            })
                            .query(Map.of("limit", "1", "userId", "alice", "cursor", CURSOR))),
            Map.entry(
                    "shortTerm().getConversationMetadata",
                    Case.of(c -> c.shortTerm().getConversationMetadata(CONV), r -> {
                        Conversation conv = as(r, Conversation.class);
                        assertThat(conv.id()).isEqualTo(CONV);
                        assertThat(conv.userId()).contains("alice");
                        assertThat(conv.createdAt()).contains(T1);
                        assertThat(conv.metadata()).isEqualTo(RETURNED_METADATA);
                    })),
            Map.entry(
                    "shortTerm().deleteConversation",
                    Case.of(
                                    c -> c.shortTerm().deleteConversation(CONV, ConversationPurge.EXTRACTED),
                                    r -> assertThat(r).isEqualTo(new PurgeCounts(4, 6, 2)))
                            .query(Map.of("purge", "extracted"))),
            Map.entry(
                    "shortTerm().getExtractionStatus",
                    Case.of(
                            c -> c.shortTerm().getExtractionStatus(CONV),
                            r -> assertThat(r)
                                    .isEqualTo(new ExtractionStatus(
                                            List.of(
                                                    new MessageExtractionStatus(
                                                            MSG1,
                                                            MessageRole.USER,
                                                            ExtractionState.DONE,
                                                            Instant.parse("2026-08-26T09:15:42.517Z"),
                                                            1,
                                                            null),
                                                    new MessageExtractionStatus(
                                                            MSG2,
                                                            MessageRole.ASSISTANT,
                                                            ExtractionState.ERROR,
                                                            Instant.parse("2026-08-26T09:16:05.031Z"),
                                                            2,
                                                            "extraction timed out")),
                                            Map.of("done", 1L, "error", 1L))))),
            Map.entry("shortTerm().getContext", Case.of(c -> c.shortTerm().getContext(CONV), r -> {
                ConversationContext ctx = as(r, ConversationContext.class);
                assertThat(ctx.recentMessages().get(0).id()).isEqualTo(MSG2);
                assertThat(ctx.reflections().get(0).id()).isEqualTo(REFL);
                assertThat(component(ctx.reflections().get(0), "sourceObsIds")).isEqualTo(List.of(OBS));
                assertThat(component(ctx.observations().get(0), "sourceMsgIds")).isEqualTo(List.of(MSG1, MSG2));
            })),
            Map.entry(
                    "shortTerm().bulkAddMessages",
                    Case.of(
                                    c -> c.shortTerm()
                                            .bulkAddMessages(
                                                    CONV,
                                                    List.of(
                                                            new NewMessage(
                                                                    MessageRole.USER,
                                                                    "Find hotels in Zermatt",
                                                                    SENT_METADATA),
                                                            NewMessage.assistant("Here are three hotels."))),
                                    r -> {
                                        List<Message> messages = listOf(r, Message.class);
                                        assertThat(messages)
                                                .extracting(Message::id)
                                                .containsExactly(MSG1, MSG2);
                                        assertThat(messages.get(0).metadata()).isEqualTo(RETURNED_METADATA);
                                    })
                            .sent(body -> assertThat(
                                            (Object) JSON.convertValue(body.at("/messages/0/metadata"), Map.class))
                                    .isEqualTo(SENT_METADATA))),
            Map.entry("shortTerm().getObservations", Case.of(c -> c.shortTerm().getObservations(CONV, 10), r -> {
                List<Observation> list = listOf(r, Observation.class);
                assertThat(list.get(0).id()).isEqualTo(OBS);
                assertThat(component(list.get(0), "sourceMsgIds")).isEqualTo(List.of(MSG1, MSG2));
            })),
            Map.entry("shortTerm().getReflections", Case.of(c -> c.shortTerm().getReflections(CONV), r -> {
                List<Reflection> list = listOf(r, Reflection.class);
                assertThat(list.get(0).id()).isEqualTo(REFL);
                assertThat(component(list.get(0), "sourceObsIds")).isEqualTo(List.of(OBS));
                assertThat(component(list.get(0), "supersededById")).isEqualTo(REFL0);
            })),
            Map.entry(
                    "deleteUserMemory",
                    Case.of(
                                    c -> c.deleteUserMemory("alice"),
                                    r -> assertThat(as(r, UserMemoryDeletion.class))
                                            .isEqualTo(new UserMemoryDeletion(
                                                    "alice", new UserMemoryCounts(2, 7, 3, 1, 0, 1, 1, 1, 2, 1))))
                            .query(Map.of("userId", "alice"))),

            // Long-term memory
            Map.entry(
                    "longTerm().addEntity",
                    Case.of(
                                    c -> c.longTerm()
                                            .addEntity(new NewEntity(
                                                    "Alice", "PERSON", "A traveller", SENT_PROPERTIES, "alice")),
                                    r -> {
                                        Entity e = as(r, Entity.class);
                                        assertThat(List.of(e.id(), e.name(), e.type(), e.description(), e.userId()))
                                                .containsExactly(ENT1, "Alice", "PERSON", "A traveller", "alice");
                                        assertThat(e.getResolution()).isEmpty();
                                    })
                            .sent(body -> assertThat(body).isEqualTo(json("""
                                            {"name":"Alice","type":"PERSON","description":"A traveller",
                                             "properties":{"home_town":"Bern"},"userId":"alice"}
                                            """)))),
            Map.entry(
                    "longTerm().bulkAddEntities",
                    Case.of(
                                    c -> c.longTerm()
                                            .bulkAddEntities(List.of(
                                                    new NewEntity(
                                                            "Alice", "PERSON", "A traveller", SENT_PROPERTIES, "alice"),
                                                    new NewEntity("Alice Smith", "PERSON", null, "alice"),
                                                    new NewEntity("Zermat", "LOCATION", null, null),
                                                    new NewEntity("Matterhorn", "Peak", null, null))),
                                    r -> assertThat(as(r, BulkEntitiesResult.class))
                                            .isEqualTo(new BulkEntitiesResult(
                                                    1,
                                                    1,
                                                    1,
                                                    1,
                                                    List.of(
                                                            new BulkEntityOutcome(
                                                                    0, "Alice", "PERSON", ENT1, "created", null, null,
                                                                    "alice", null),
                                                            new BulkEntityOutcome(
                                                                    1,
                                                                    "Alice Smith",
                                                                    "PERSON",
                                                                    ENT1,
                                                                    "merged",
                                                                    ENT1,
                                                                    null,
                                                                    "alice",
                                                                    null),
                                                            new BulkEntityOutcome(
                                                                    2,
                                                                    "Zermat",
                                                                    "LOCATION",
                                                                    ENT3,
                                                                    "review_pending",
                                                                    null,
                                                                    ENT2,
                                                                    null,
                                                                    null),
                                                            new BulkEntityOutcome(
                                                                    3,
                                                                    "Matterhorn",
                                                                    "Peak",
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    "Type \"Peak\" is not declared in the active"
                                                                            + " ontology (revision 2)")))))
                            .sent(body -> assertThat(body).isEqualTo(json("""
                                    {"entities":[
                                      {"name":"Alice","type":"PERSON","description":"A traveller",
                                       "properties":{"home_town":"Bern"},"userId":"alice"},
                                      {"name":"Alice Smith","type":"PERSON","userId":"alice"},
                                      {"name":"Zermat","type":"LOCATION"},
                                      {"name":"Matterhorn","type":"Peak"}
                                    ]}
                                    """)))),
            Map.entry(
                    "longTerm().searchEntities",
                    Case.of(c -> c.longTerm().searchEntities(new EntitySearch("Alice", "PERSON", 5, "alice")), r -> {
                                List<Entity> list = listOf(r, Entity.class);
                                assertThat(List.of(
                                                list.get(0).id(),
                                                list.get(0).name(),
                                                list.get(0).type(),
                                                list.get(0).userId()))
                                        .containsExactly(ENT1, "Alice", "PERSON", "alice");
                            })
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("query", "Alice")
                                            .put("type", "PERSON")
                                            .put("limit", 5)
                                            .put("userId", "alice")))),
            Map.entry(
                    "longTerm().listEntities",
                    Case.of(
                                    c -> c.longTerm()
                                            .listEntities(new ListEntities(
                                                    "PERSON",
                                                    2,
                                                    null,
                                                    EntitySort.NAME,
                                                    SortOrder.ASC,
                                                    ENTITY_CURSOR,
                                                    Instant.parse("2026-08-01T00:00:00Z"),
                                                    Instant.parse("2026-08-31T23:59:59.500Z"))),
                                    r -> {
                                        EntityPage page = as(r, EntityPage.class);
                                        assertThat(page.nextCursor()).isEqualTo(NEXT_ENTITY_CURSOR);
                                        assertThat(page.entities())
                                                .extracting(
                                                        Entity::id,
                                                        Entity::name,
                                                        Entity::type,
                                                        Entity::description,
                                                        Entity::createdAt,
                                                        Entity::userId,
                                                        Entity::confidence,
                                                        Entity::sourceStage)
                                                .containsExactly(
                                                        tuple(
                                                                ENT1,
                                                                "Alice",
                                                                "PERSON",
                                                                "A traveller",
                                                                T1,
                                                                "alice",
                                                                0.9,
                                                                "extraction"),
                                                        tuple(
                                                                ENT15,
                                                                "Bob",
                                                                "PERSON",
                                                                "",
                                                                Instant.parse("2026-08-27T10:00:00Z"),
                                                                null,
                                                                null,
                                                                null));
                                    })
                            .query(Map.of(
                                    "type",
                                    "PERSON",
                                    "limit",
                                    "2",
                                    "sort",
                                    "name",
                                    "order",
                                    "asc",
                                    "cursor",
                                    ENTITY_CURSOR,
                                    "from",
                                    "2026-08-01T00:00:00Z",
                                    "to",
                                    "2026-08-31T23:59:59.500Z"))),
            Map.entry(
                    "longTerm().getEntityByName",
                    Case.of(c -> c.longTerm().getEntityByName(new EntityLookup("Alice", "PERSON", "alice")), r -> {
                                Optional<Entity> e = optionalOf(r, Entity.class);
                                assertThat(e)
                                        .hasValueSatisfying(entity ->
                                                assertThat(entity.id()).isEqualTo(ENT1));
                            })
                            .query(Map.of("name", "Alice", "type", "PERSON", "userId", "alice"))),
            Map.entry(
                    "longTerm().getRelatedEntities",
                    Case.of(
                                    c -> c.longTerm()
                                            .getRelatedEntities(new RelatedEntityLookup(ENT1, "knows", 3, 2, "alice")),
                                    r -> assertThat(as(r, RelatedEntityList.class))
                                            .usingRecursiveComparison()
                                            .isEqualTo(new RelatedEntityList(
                                                    List.of(
                                                            new RelatedEntity(
                                                                    new Entity(
                                                                            ENT2,
                                                                            "Zermatt",
                                                                            "LOCATION",
                                                                            "A village below the Matterhorn",
                                                                            T1,
                                                                            List.of(),
                                                                            null,
                                                                            "alice",
                                                                            0.8,
                                                                            "extraction"),
                                                                    1),
                                                            new RelatedEntity(
                                                                    new Entity(
                                                                            ENT3,
                                                                            "Gornergrat",
                                                                            "LOCATION",
                                                                            "",
                                                                            T2,
                                                                            List.of(),
                                                                            null,
                                                                            "alice",
                                                                            null,
                                                                            null),
                                                                    2)),
                                                    true)))
                            .query(Map.of("depth", "3", "relationshipType", "knows", "limit", "2", "userId", "alice"))),
            Map.entry(
                    "longTerm().getEntity",
                    Case.of(c -> c.longTerm().getEntity(ENT1, "alice"), r -> {
                                Entity e = as(r, Entity.class);
                                assertThat(e.name()).isEqualTo("Alice");
                                var rel = e.relationships().get(0);
                                assertThat(List.of(rel.id(), rel.type(), rel.targetId(), rel.targetName()))
                                        .containsExactly(REL.toString(), "VISITED", ENT2, "Zermatt");
                                assertThat(component(rel, "direction")).isEqualTo("out");
                            })
                            .query(Map.of("userId", "alice"))),
            Map.entry(
                    "longTerm().getEntityHistory",
                    Case.of(c -> c.longTerm().getEntityHistory(ENT1, "alice"), r -> {
                                EntityHistory h = as(r, EntityHistory.class);
                                assertThat(h.entityId()).isEqualTo(ENT1);
                                var m = h.mentions().get(0);
                                assertThat(List.of(m.conversationId(), m.messageId(), m.timestamp()))
                                        .containsExactly(CONV, MSG1, T1);
                            })
                            .query(Map.of("userId", "alice"))),
            Map.entry("longTerm().deleteEntity", Case.of(c -> c.longTerm().deleteEntity(ENT1), r -> {})),
            Map.entry(
                    "longTerm().updateEntity",
                    Case.of(
                                    c -> c.longTerm()
                                            .updateEntity(
                                                    ENT1, new EntityUpdate("Alice Smith", "A frequent traveller")),
                                    r -> {
                                        Entity e = as(r, Entity.class);
                                        assertThat(List.of(e.id(), e.name(), e.description()))
                                                .containsExactly(ENT1, "Alice Smith", "A frequent traveller");
                                        assertThat(e.createdAt()).isEqualTo(T1);
                                    })
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("name", "Alice Smith")
                                            .put("description", "A frequent traveller")))),
            Map.entry(
                    "longTerm().setEntityFeedback",
                    Case.of(
                                    c -> c.longTerm().setEntityFeedback(ENT1, 0.9, true),
                                    r -> assertThat((EntityFeedbackResult) r)
                                            .isEqualTo(new EntityFeedbackResult(ENT1, true)))
                            .sent(body -> {
                                assertThat(body.get("userScore").asDouble()).isEqualTo(0.9);
                                assertThat(body.get("confirmed").asBoolean()).isTrue();
                            })),
            Map.entry(
                    "longTerm().mergeEntities",
                    Case.of(
                            c -> c.longTerm().mergeEntities(ENT2, ENT1),
                            r -> assertThat((EntityMergeResult) r)
                                    .isEqualTo(new EntityMergeResult(ENT2, ENT1, "merged")))),
            Map.entry(
                    "longTerm().getEntityGraph",
                    Case.of(
                                    c -> c.longTerm()
                                            .getEntityGraph(new GetEntityGraph(
                                                    2,
                                                    "alice",
                                                    "PERSON",
                                                    Instant.parse("2026-08-01T00:00:00Z"),
                                                    Instant.parse("2026-08-31T23:59:59Z"))),
                                    r -> assertThat(as(r, EntityGraph.class))
                                            .isEqualTo(new EntityGraph(
                                                    List.of(
                                                            new EntityGraphNode(ENT16, "Carol", "PERSON"),
                                                            new EntityGraphNode(ENT1, "Alice", "PERSON")),
                                                    List.of(new EntityGraphEdge(REL3.toString(), ENT1, ENT16, "KNOWS")),
                                                    true)))
                            .query(Map.of(
                                    "limit",
                                    "2",
                                    "userId",
                                    "alice",
                                    "type",
                                    "PERSON",
                                    "from",
                                    "2026-08-01T00:00:00Z",
                                    "to",
                                    "2026-08-31T23:59:59Z"))),
            Map.entry(
                    "longTerm().countEntities",
                    Case.of(
                                    c -> c.longTerm().countEntities("alice"),
                                    r -> assertThat(as(r, Long.class)).isEqualTo(3L))
                            .query(Map.of("userId", "alice"))),
            Map.entry(
                    "longTerm().addRelationship",
                    Case.of(
                                    c -> c.longTerm()
                                            .addRelationship(new NewRelationship(
                                                    ENT1, ENT2, "VISITED", 0.8, SENT_METADATA, "alice")),
                                    r -> assertThat(as(r, Relationship.class))
                                            .isEqualTo(new Relationship(
                                                    REL.toString(), ENT1, ENT2, "VISITED", "visited", 0.8, true)))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("sourceId", ENT1.toString())
                                            .put("targetId", ENT2.toString())
                                            .put("relationshipType", "VISITED")
                                            .put("confidence", 0.8)
                                            .put("userId", "alice")
                                            .set(
                                                    "properties",
                                                    JSON.createObjectNode().put("trip_id", "t-1"))))),
            Map.entry(
                    "longTerm().bulkAddRelationships",
                    Case.of(
                                    c -> c.longTerm()
                                            .bulkAddRelationships(List.of(
                                                    new NewRelationship(
                                                            ENT1, ENT2, "VISITED", 0.8, SENT_METADATA, "alice"),
                                                    new NewRelationship(ENT1, ENT3, "admires", null, null, null),
                                                    new NewRelationship(ENT2, ENT4, "NEAR", null, null, null))),
                                    r -> assertThat(as(r, BulkRelationshipsResult.class))
                                            .isEqualTo(new BulkRelationshipsResult(
                                                    1,
                                                    1,
                                                    1,
                                                    List.of(
                                                            new BulkRelationshipOutcome(
                                                                    0,
                                                                    REL.toString(),
                                                                    ENT1,
                                                                    ENT2,
                                                                    "VISITED",
                                                                    "visited",
                                                                    0.8,
                                                                    true,
                                                                    null),
                                                            new BulkRelationshipOutcome(
                                                                    1,
                                                                    REL2.toString(),
                                                                    ENT1,
                                                                    ENT3,
                                                                    "RELATED_TO",
                                                                    "admires",
                                                                    0.9,
                                                                    false,
                                                                    null),
                                                            new BulkRelationshipOutcome(
                                                                    2,
                                                                    null,
                                                                    ENT2,
                                                                    ENT4,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    false,
                                                                    "source or target entity not found in this"
                                                                            + " workspace")))))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(json("""
                                    {"relationships":[
                                      {"sourceId":"%s","targetId":"%s","relationshipType":"VISITED","confidence":0.8,
                                       "properties":{"trip_id":"t-1"},"userId":"alice"},
                                      {"sourceId":"%s","targetId":"%s","relationshipType":"admires"},
                                      {"sourceId":"%s","targetId":"%s","relationshipType":"NEAR"}
                                    ]}
                                    """.formatted(ENT1, ENT2, ENT1, ENT3, ENT2, ENT4))))),
            Map.entry(
                    "longTerm().expandGraph",
                    Case.of(
                                    c -> c.longTerm()
                                            .expandGraph(new GraphExpansion(
                                                    ENT1.toString(), List.of(ENT3.toString()), 2, "alice")),
                                    r -> assertThat(as(r, ExpandedGraph.class))
                                            .isEqualTo(new ExpandedGraph(
                                                    List.of(
                                                            new ExpandedNode(
                                                                    ENT2.toString(),
                                                                    List.of("Entity", "LOCATION"),
                                                                    Map.of(
                                                                            "id",
                                                                            ENT2.toString(),
                                                                            "name",
                                                                            "Zermatt",
                                                                            "type",
                                                                            "LOCATION",
                                                                            "aliases",
                                                                            List.of("Zermatt VS"),
                                                                            "mention_count",
                                                                            3)),
                                                            new ExpandedNode(
                                                                    MSG1.toString(),
                                                                    List.of("Message"),
                                                                    Map.of(
                                                                            "id",
                                                                            MSG1.toString(),
                                                                            "role",
                                                                            "user",
                                                                            "content",
                                                                            "Alice is planning a trip to"
                                                                                    + " Zermatt."))),
                                                    List.of(
                                                            new ExpandedEdge(
                                                                    ENT1 + "|VISITED|" + ENT2,
                                                                    ENT1.toString(),
                                                                    ENT2.toString(),
                                                                    "VISITED",
                                                                    "",
                                                                    0.8,
                                                                    "api",
                                                                    "visited",
                                                                    0),
                                                            new ExpandedEdge(
                                                                    MSG1 + "|MENTIONS|" + ENT1,
                                                                    MSG1.toString(),
                                                                    ENT1.toString(),
                                                                    "MENTIONS",
                                                                    "",
                                                                    0.95,
                                                                    "llm",
                                                                    "",
                                                                    1)),
                                                    true,
                                                    5,
                                                    2)))
                            .sent(body -> assertThat(body).isEqualTo(json("""
                                    {"nodeId":"%s","loadedIds":["%s"],"depth":2,"userId":"alice"}
                                    """.formatted(ENT1, ENT3))))),

            // Reasoning memory
            Map.entry(
                    "reasoning().startTrace",
                    Case.of(
                                    c -> c.reasoning()
                                            .startTrace(
                                                    CONV,
                                                    new NewReasoningTrace(
                                                            "Find a hotel in Zermatt", SENT_METADATA, MSG1)),
                                    r -> assertThat(as(r, ReasoningTrace.class))
                                            .usingRecursiveComparison()
                                            .isEqualTo(new ReasoningTrace(
                                                    TRACE,
                                                    CONV,
                                                    "Find a hotel in Zermatt",
                                                    List.of(),
                                                    null,
                                                    null,
                                                    T1,
                                                    null,
                                                    "alice",
                                                    null,
                                                    null,
                                                    null,
                                                    null,
                                                    T1)))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("conversationId", CONV.toString())
                                            .put("task", "Find a hotel in Zermatt")
                                            .put("triggeredByMessageId", MSG1.toString())
                                            .set(
                                                    "metadata",
                                                    JSON.createObjectNode().put("trip_id", "t-1"))))),
            Map.entry(
                    "reasoning().completeTrace",
                    Case.of(
                                    c -> c.reasoning()
                                            .completeTrace(
                                                    TRACE,
                                                    new TraceCompletion(
                                                            "Booked the Hotel Matterhorn",
                                                            true,
                                                            "none",
                                                            SENT_METRICS,
                                                            List.of(ENT2))),
                                    r -> assertThat(as(r, ReasoningTrace.class))
                                            .usingRecursiveComparison()
                                            .isEqualTo(new ReasoningTrace(
                                                    TRACE,
                                                    CONV,
                                                    "Find a hotel in Zermatt",
                                                    List.of(),
                                                    "Booked the Hotel Matterhorn",
                                                    true,
                                                    T1,
                                                    T2,
                                                    "alice",
                                                    null,
                                                    null,
                                                    null,
                                                    null,
                                                    T2)))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("outcome", "Booked the Hotel Matterhorn")
                                            .put("success", true)
                                            .put("errorKind", "none")
                                            .<ObjectNode>set(
                                                    "metrics",
                                                    JSON.createObjectNode()
                                                            .put("latency_ms", 820.5)
                                                            .put("tokens", 1200.0))
                                            .set(
                                                    "relatedEntityIds",
                                                    JSON.createArrayNode().add(ENT2.toString()))))),
            Map.entry(
                    "reasoning().getTraceWithSteps",
                    Case.of(
                            c -> c.reasoning().getTraceWithSteps(TRACE),
                            r -> assertThat(optionalOf(r, ReasoningTrace.class))
                                    .get()
                                    .usingRecursiveComparison()
                                    .isEqualTo(new ReasoningTrace(
                                            TRACE,
                                            CONV,
                                            "Find a hotel in Zermatt",
                                            List.of(new ReasoningStep(
                                                    STEP,
                                                    TRACE,
                                                    1,
                                                    "Look up hotels",
                                                    "search_hotels",
                                                    "No hotel has a free room",
                                                    List.of(
                                                            new ToolCall(
                                                                    TOOL,
                                                                    null,
                                                                    "search_hotels",
                                                                    "{\"city\":\"Zermatt\"}",
                                                                    null,
                                                                    ToolCallStatus.TIMEOUT,
                                                                    Duration.ofMillis(5000),
                                                                    Instant.parse("2026-08-26T09:15:31Z"),
                                                                    "upstream timed out"),
                                                            new ToolCall(
                                                                    TOOL2,
                                                                    null,
                                                                    "search_hotels",
                                                                    "{\"city\":\"Zermatt\"}",
                                                                    "{\"hotels\":[]}",
                                                                    ToolCallStatus.SUCCESS,
                                                                    Duration.ofMillis(120),
                                                                    Instant.parse("2026-08-26T09:15:37Z"),
                                                                    null)),
                                                    CONV,
                                                    Map.of("model", "gpt-4o"),
                                                    T1)),
                                            "No hotel had a free room",
                                            false,
                                            T1,
                                            Instant.parse("2026-08-26T09:16:10Z"),
                                            "alice",
                                            "no_results",
                                            Map.of("latencyMs", 820.5, "tokens", 1200.0),
                                            Map.of("channel", "web"),
                                            null,
                                            Instant.parse("2026-08-26T09:16:10Z"))))),
            Map.entry(
                    "reasoning().listTraces",
                    Case.of(
                                    c -> c.reasoning().listTraces(new ListTraces(CONV, 1, 2, "alice")),
                                    r -> assertThat(as(r, TracePage.class))
                                            .usingRecursiveComparison()
                                            .isEqualTo(new TracePage(
                                                    List.of(new ReasoningTrace(
                                                            TRACE,
                                                            CONV,
                                                            "Find a hotel in Zermatt",
                                                            List.of(new ReasoningStep(
                                                                    STEP,
                                                                    TRACE,
                                                                    1,
                                                                    "Look up hotels",
                                                                    "search_hotels",
                                                                    "No hotel has a free room",
                                                                    List.of(
                                                                            new ToolCall(
                                                                                    TOOL,
                                                                                    null,
                                                                                    "search_hotels",
                                                                                    "{\"city\":\"Zermatt\"}",
                                                                                    null,
                                                                                    ToolCallStatus.TIMEOUT,
                                                                                    Duration.ofMillis(5000),
                                                                                    Instant.parse(
                                                                                            "2026-08-26T09:15:31Z"),
                                                                                    "upstream timed out"),
                                                                            new ToolCall(
                                                                                    TOOL2,
                                                                                    null,
                                                                                    "search_hotels",
                                                                                    "{\"city\":\"Zermatt\"}",
                                                                                    null,
                                                                                    ToolCallStatus.SUCCESS,
                                                                                    Duration.ofMillis(120),
                                                                                    Instant.parse(
                                                                                            "2026-08-26T09:15:37Z"),
                                                                                    null)),
                                                                    CONV,
                                                                    Map.of("model", "gpt-4o"),
                                                                    T1)),
                                                            "No hotel had a free room",
                                                            false,
                                                            T1,
                                                            Instant.parse("2026-08-26T09:16:10Z"),
                                                            "alice",
                                                            "no_results",
                                                            Map.of("latencyMs", 820.5, "tokens", 1200.0),
                                                            Map.of("channel", "web"),
                                                            null,
                                                            Instant.parse("2026-08-26T09:16:10Z"))),
                                                    true)))
                            .query(Map.of(
                                    "conversationId",
                                    CONV.toString(),
                                    "limit",
                                    "1",
                                    "offset",
                                    "2",
                                    "userId",
                                    "alice"))),
            Map.entry(
                    "reasoning().recordStep",
                    Case.of(
                                    c -> c.reasoning()
                                            .recordStep(
                                                    CONV,
                                                    new NewAgentStep(
                                                            "Look up hotels",
                                                            "search_hotels",
                                                            "Found 3 hotels",
                                                            TRACE,
                                                            SENT_METADATA)),
                                    r -> {
                                        AgentStep s = as(r, AgentStep.class);
                                        assertThat(List.of(
                                                        s.id(),
                                                        s.conversationId(),
                                                        s.reasoning(),
                                                        s.actionTaken(),
                                                        s.result(),
                                                        s.traceId(),
                                                        s.stepNumber()))
                                                .containsExactly(
                                                        STEP,
                                                        CONV,
                                                        "Look up hotels",
                                                        "search_hotels",
                                                        Optional.of("Found 3 hotels"),
                                                        Optional.of(TRACE),
                                                        Optional.of(1));
                                    })
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("conversationId", CONV.toString())
                                            .put("traceId", TRACE.toString())
                                            .put("reasoning", "Look up hotels")
                                            .put("actionTaken", "search_hotels")
                                            .put("result", "Found 3 hotels")
                                            .set(
                                                    "metadata",
                                                    JSON.createObjectNode().put("trip_id", "t-1"))))),
            Map.entry(
                    "reasoning().recordToolCall",
                    Case.of(
                                    c -> c.reasoning()
                                            .recordToolCall(
                                                    STEP,
                                                    NewToolCall.builder("search_hotels", "{\"city\":\"Zermatt\"}")
                                                            .output("{\"count\":3}")
                                                            .duration(Duration.ofMillis(120))
                                                            .messageId(MSG1)
                                                            .touchedEntityIds(List.of(ENT2))
                                                            .build()),
                                    r -> {
                                        ToolCall t = as(r, ToolCall.class);
                                        assertThat(List.of(t.id(), t.toolName()))
                                                .containsExactly(TOOL, "search_hotels");
                                    })
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("stepId", STEP.toString())
                                            .put("toolName", "search_hotels")
                                            .put("input", "{\"city\":\"Zermatt\"}")
                                            .put("status", "success")
                                            .put("output", "{\"count\":3}")
                                            .put("durationMs", 120)
                                            .put("messageId", MSG1.toString())
                                            .set(
                                                    "touchedEntityIds",
                                                    JSON.createArrayNode().add(ENT2.toString()))))),
            Map.entry(
                    "reasoning().getToolStats",
                    Case.of(
                                    c -> c.reasoning().getToolStats("search_hotels"),
                                    r -> assertThat(listOf(r, ToolStats.class))
                                            .containsExactly(
                                                    new ToolStats("search_hotels", 3, 2, 1, 0.6667, 120.5, T1)))
                            .query(Map.of("toolName", "search_hotels"))),
            Map.entry(
                    "reasoning().getSimilarTraces",
                    Case.of(
                                    c -> c.reasoning()
                                            .getSimilarTraces(new TraceSearch(
                                                    "Find a hotel in Zermatt", 3, false, 0.5, CONV, "alice")),
                                    r -> assertThat(listOf(r, ReasoningTrace.class))
                                            .usingRecursiveFieldByFieldElementComparator()
                                            .containsExactly(new ReasoningTrace(
                                                    TRACE,
                                                    CONV,
                                                    "Find a hotel in Zermatt",
                                                    List.of(new ReasoningStep(
                                                            STEP,
                                                            TRACE,
                                                            1,
                                                            "Look up hotels",
                                                            "search_hotels",
                                                            "Found 3 hotels",
                                                            List.of(new ToolCall(
                                                                    TOOL,
                                                                    null,
                                                                    "search_hotels",
                                                                    "{\"city\":\"Zermatt\"}",
                                                                    null,
                                                                    ToolCallStatus.SUCCESS,
                                                                    Duration.ofMillis(120),
                                                                    T1,
                                                                    null)),
                                                            CONV,
                                                            null,
                                                            T1)),
                                                    "Booked the Hotel Matterhorn",
                                                    true,
                                                    T1,
                                                    Instant.parse("2026-08-26T09:20:00Z"),
                                                    "alice",
                                                    null,
                                                    null,
                                                    null,
                                                    0.92,
                                                    Instant.parse("2026-08-26T09:20:00Z"))))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("query", "Find a hotel in Zermatt")
                                            .put("limit", 3)
                                            .put("successOnly", false)
                                            .put("minScore", 0.5)
                                            .put("conversationId", CONV.toString())
                                            .put("userId", "alice")))),
            Map.entry(
                    "reasoning().searchSteps",
                    Case.of(
                                    c -> c.reasoning()
                                            .searchSteps(new StepSearch("hotels in Zermatt", 5, true, 0.5, "alice")),
                                    r -> assertThat(listOf(r, StepMatch.class))
                                            .usingRecursiveFieldByFieldElementComparator()
                                            .containsExactly(new StepMatch(
                                                    new ReasoningStep(
                                                            STEP,
                                                            TRACE,
                                                            1,
                                                            "Look up hotels",
                                                            "search_hotels",
                                                            "Found 3 hotels",
                                                            List.of(new ToolCall(
                                                                    TOOL,
                                                                    null,
                                                                    "search_hotels",
                                                                    "{\"city\":\"Zermatt\"}",
                                                                    null,
                                                                    ToolCallStatus.SUCCESS,
                                                                    Duration.ofMillis(120),
                                                                    T1,
                                                                    null)),
                                                            CONV,
                                                            Map.of("model", "gpt-4o"),
                                                            T1),
                                                    0.88,
                                                    "Find a hotel in Zermatt",
                                                    "Booked the Hotel Matterhorn",
                                                    true)))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("query", "hotels in Zermatt")
                                            .put("limit", 5)
                                            .put("successOnly", true)
                                            .put("minScore", 0.5)
                                            .put("userId", "alice")))),
            Map.entry(
                    "reasoning().linkTraceToMessage",
                    Case.of(
                                    c -> c.reasoning().linkTraceToMessage(TRACE, MSG1),
                                    r -> assertThat(r).isNull())
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode().put("messageId", MSG1.toString())))),
            Map.entry("reasoning().listSteps", Case.of(c -> c.reasoning().listSteps(CONV), r -> {
                List<AgentStep> steps = listOf(r, AgentStep.class);
                assertThat(List.of(
                                steps.get(0).id(),
                                steps.get(0).reasoning(),
                                steps.get(0).traceId(),
                                steps.get(0).stepNumber()))
                        .containsExactly(STEP, "Look up hotels", Optional.of(TRACE), Optional.of(1));
            })),
            Map.entry("reasoning().explainStep", Case.of(c -> c.reasoning().explainStep(STEP), r -> {
                AgentStepExplanation s = as(r, AgentStepExplanation.class);
                assertThat(List.of(s.step().id(), s.step().actionTaken())).containsExactly(STEP, "search_hotels");
                assertThat(List.of(
                                s.toolCalls().get(0).id(), s.toolCalls().get(0).toolName()))
                        .containsExactly(TOOL, "search_hotels");
                assertThat(List.of(
                                s.influencedEntities().get(0).id(),
                                s.influencedEntities().get(0).name()))
                        .containsExactly(ENT2, "Zermatt");
            })),
            Map.entry(
                    "reasoning().getTraceByConversation",
                    Case.of(c -> c.reasoning().getTraceByConversation(CONV), r -> {
                        ConversationTrace t = as(r, ConversationTrace.class);
                        assertThat(List.of(
                                        t.conversationId(),
                                        t.steps().get(0).id(),
                                        t.toolCalls().get(0).id()))
                                .containsExactly(CONV, STEP, TOOL);
                        assertThat(List.of(
                                        t.steps().get(0).traceId(),
                                        t.steps().get(0).stepNumber()))
                                .containsExactly(Optional.of(TRACE), Optional.of(1));
                    })),
            Map.entry(
                    "reasoning().getEntityProvenance",
                    Case.of(c -> c.reasoning().getEntityProvenance(ENT2), r -> {
                        EntityProvenance p = as(r, EntityProvenance.class);
                        assertThat(List.of(p.entityId(), p.steps().get(0).id())).containsExactly(ENT2, STEP);
                    })),

            // Query console
            Map.entry(
                    "query().cypher",
                    Case.of(
                                    c -> c.query()
                                            .cypher(
                                                    "MATCH (e:Entity {userId: $user_id}) RETURN e.name AS entityName ORDER BY entityName",
                                                    Map.of("user_id", "alice"),
                                                    1000),
                                    r -> {
                                        CypherResult result = as(r, CypherResult.class);
                                        assertThat(result.columns()).containsExactly("entityName");
                                        assertThat(result.rows().get(0)).isEqualTo(Map.of("entityName", "Alice"));
                                        assertThat(List.of(result.offset(), result.hasMore()))
                                                .containsExactly(1000, true);
                                        assertThat(result.getNextOffset()).contains(1001);
                                    })
                            .sent(body -> {
                                assertThat((Object) JSON.convertValue(body.get("params"), Map.class))
                                        .isEqualTo(Map.of("user_id", "alice"));
                                assertThat(body.get("offset").asInt()).isEqualTo(1000);
                            })),

            // Auth
            Map.entry("auth().listApiKeys", Case.of(c -> c.auth().listApiKeys(), r -> {
                List<ApiKey> keys = listOf(r, ApiKey.class);
                assertThat(List.of(
                                keys.get(0).id(),
                                keys.get(0).label(),
                                keys.get(0).workspaceId()))
                        .containsExactly(KEY, "ci", WS);
                assertThat(keys.get(0).scopes()).containsExactly("memory:read", "memory:write");
                assertThat(keys.get(0).createdAt()).isEqualTo(T1);
                assertThat(keys.get(0).expiresAt()).isEqualTo(Instant.parse("2026-11-24T09:15:30Z"));
            })),
            Map.entry(
                    "auth().createApiKey",
                    Case.of(
                                    c -> c.auth()
                                            .createApiKey(new NewApiKey("ci", ApiKeyCategory.WORKSPACE, WS, true, 60)),
                                    r -> {
                                        ApiKey k = as(r, ApiKey.class);
                                        assertThat(List.of(k.id(), k.key(), k.label(), k.workspaceId()))
                                                .containsExactly(KEY, "nams_contract-created", "ci", WS);
                                        assertThat(k.category()).isEqualTo(ApiKeyCategory.WORKSPACE);
                                        assertThat(k.expiresAt()).isEqualTo(Instant.parse("2026-08-26T10:15:30Z"));
                                    })
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of(
                                            "label",
                                            "ci",
                                            "category",
                                            "workspace",
                                            "workspaceId",
                                            WS,
                                            "allowProvision",
                                            true,
                                            "expiresInMinutes",
                                            60)))),
            Map.entry("auth().revokeApiKey", Case.of(c -> c.auth().revokeApiKey(KEY), r -> {})),
            Map.entry("auth().rotateApiKey", Case.of(c -> c.auth().rotateApiKey(KEY), r -> {
                ApiKey k = as(r, ApiKey.class);
                assertThat(List.of(k.id(), k.key(), k.label())).containsExactly(KEY, "nams_contract-rotated", "ci");
                assertThat(k.expiresAt()).isEqualTo(Instant.parse("2026-08-26T10:45:30Z"));
            })),
            Map.entry("auth().revealApiKey", Case.of(c -> c.auth().revealApiKey(KEY), r -> {
                ApiKey k = as(r, ApiKey.class);
                assertThat(List.of(k.id(), k.key())).containsExactly(KEY, "nams_contract-revealed");
            })),
            Map.entry("auth().refreshAccessToken", Case.of(c -> c.auth().refreshAccessToken("contract-refresh"), r -> {
                AccessTokenPair p = as(r, AccessTokenPair.class);
                assertThat(List.of(p.accessToken(), p.refreshToken()))
                        .containsExactly("contract-access-token", "contract-refresh-token");
            })),

            // Ontologies
            Map.entry(
                    "ontology().list",
                    Case.of(
                            c -> c.ontology().list(),
                            r -> assertThat(listOf(r, OntologySummary.class))
                                    .containsExactly(new OntologySummary(
                                            ONT,
                                            "travel",
                                            "Travel",
                                            "Trips and places",
                                            "plane",
                                            "Go places",
                                            false,
                                            2,
                                            true)))),
            Map.entry(
                    "ontology().listPendingTypes (GET /v1/ontologies/pending-types)",
                    Case.of(
                            c -> c.ontology().listPendingTypes(),
                            r -> assertThat(listOf(r, PendingType.class)).containsExactly(LODGE, CONCIERGE))),
            Map.entry(
                    "ontology().listPendingTypes (GET /v1/ontologies/{id}/pending-types)",
                    Case.of(
                                    c -> c.ontology().listPendingTypes(ONT),
                                    r -> assertThat(listOf(r, PendingType.class))
                                            .containsExactly(LODGE, HOSTEL, CONCIERGE, PORTER))
                            .path("/v1/ontologies/" + ONT + "/pending-types")),
            Map.entry(
                    "ontology().mapPendingType",
                    Case.of(
                                    c -> c.ontology().mapPendingType(ONT, LODGE.id(), "Hotel"),
                                    r -> assertThat(as(r, OntologyVersion.class))
                                            .isEqualTo(new OntologyVersion(
                                                    VER3,
                                                    ONT,
                                                    3,
                                                    "strict",
                                                    new OntologyDocument(
                                                            TRAVEL.domain(),
                                                            TRAVEL.entityTypes(),
                                                            TRAVEL.relationships(),
                                                            Map.of(
                                                                    "inn",
                                                                    "Hotel",
                                                                    "guesthouse",
                                                                    "Hotel",
                                                                    "Lodge",
                                                                    "Hotel")),
                                                    "sha256:7a9c",
                                                    "alice",
                                                    T2.toString(),
                                                    "Mapped \"Lodge\" -> Hotel")))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode().put("target", "Hotel")))
                            .path("/v1/ontologies/" + ONT + "/pending-types/" + LODGE.id() + "/map")),
            Map.entry(
                    "ontology().getVersion",
                    Case.of(
                            c -> c.ontology().getVersion(ONT, 2),
                            r -> assertThat(as(r, OntologyVersion.class)).isEqualTo(travelVersion(2)))),
            Map.entry(
                    "ontology().get",
                    Case.of(
                            c -> c.ontology().get(ONT),
                            r -> assertThat(as(r, Ontology.class))
                                    .isEqualTo(new Ontology(
                                            new OntologyRecord(
                                                    ONT,
                                                    "travel",
                                                    "Trips and places",
                                                    WS,
                                                    false,
                                                    "9c1d2e3",
                                                    "alice",
                                                    "2026-08-26T09:15:30Z",
                                                    null),
                                            List.of(travelVersion(2)))))),
            Map.entry(
                    "ontology().getActive",
                    Case.of(
                            c -> c.ontology().getActive(),
                            r -> assertThat(as(r, ActiveOntology.class))
                                    .isEqualTo(new ActiveOntology(TRAVEL, ONT, VER, 2, "strict", "sha256:1f2e")))),
            Map.entry(
                    "ontology().cloneTemplate",
                    Case.of(
                            c -> c.ontology().cloneTemplate("travel"),
                            r -> assertThat(as(r, OntologyVersion.class)).isEqualTo(travelVersion(1)))),
            Map.entry(
                    "ontology().create",
                    Case.of(
                                    c -> c.ontology().create(new NewOntologyRevision(TRAVEL, "strict", "Add Guest")),
                                    r -> assertThat(as(r, OntologyVersion.class))
                                            .isEqualTo(travelVersion(2)))
                            .sent(body -> assertThat(body).isEqualTo(revisionSent()))),
            Map.entry(
                    "ontology().update",
                    Case.of(
                                    c -> c.ontology()
                                            .update(ONT, new NewOntologyRevision(TRAVEL, "strict", "Add Guest")),
                                    r -> assertThat(as(r, OntologyVersion.class))
                                            .isEqualTo(travelVersion(2)))
                            .sent(body -> assertThat(body).isEqualTo(revisionSent()))),
            Map.entry(
                    "ontology().activate",
                    Case.of(
                                    c -> c.ontology().activate(VER),
                                    r -> assertThat(as(r, OntologyVersion.class))
                                            .isEqualTo(travelVersion(2)))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode().put("version_id", VER)))),
            Map.entry(
                    "ontology().delete",
                    Case.of(c -> c.ontology().delete(ONT), r -> assertThat(r).isNull())),
            Map.entry(
                    "ontology().importDocument",
                    Case.of(
                                    c -> c.ontology()
                                            .importDocument(ImportDocument.ofContent(
                                                    "{\"nodes\":[{\"id\":\"n0\",\"labels\":[\"Hotel\"]}]}", "arrows")),
                                    r -> assertThat(as(r, OntologyImportResult.class))
                                            .isEqualTo(new OntologyImportResult(
                                                    TRAVEL,
                                                    List.of(new ImportWarning(
                                                            "unknown_field",
                                                            "Ignored field colour",
                                                            "entity_types[0].colour")),
                                                    "arrows",
                                                    "travel")))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("content", "{\"nodes\":[{\"id\":\"n0\",\"labels\":[\"Hotel\"]}]}")
                                            .put("format", "arrows")))),
            Map.entry(
                    "ontology().diff",
                    Case.of(
                                    c -> c.ontology().diff(ONT, 1, 2),
                                    r -> assertThat(as(r, OntologyDiff.class))
                                            .isEqualTo(new OntologyDiff(
                                                    1,
                                                    2,
                                                    new EntityTypeDiff(
                                                            List.of(TRAVEL.entityTypes()
                                                                    .get(1)),
                                                            List.of(new EntityTypeDef("Lodging", "LOCATION")),
                                                            List.of(new EntityTypeChange(
                                                                    "Hotel", List.of("description", "properties"))),
                                                            List.of(new TypeRename("Inn", "Hotel"))),
                                                    new RelationshipDiff(
                                                            List.of(TRAVEL.relationships()
                                                                    .get(0)),
                                                            List.of(new RelationshipDef(
                                                                    "LOCATED_IN", "Hotel", "City"))),
                                                    new ModeChange("permissive", "strict"))))
                            .query(Map.of("from", "1", "to", "2"))),
            Map.entry(
                    "ontology().migrate",
                    Case.of(
                                    c -> c.ontology().migrate(ONT, MIGRATION_SPEC),
                                    r -> assertThat(as(r, MigrationJob.class))
                                            .isEqualTo(new MigrationJob(
                                                    JOB,
                                                    ONT,
                                                    WS,
                                                    MIGRATION_SPEC,
                                                    "pending",
                                                    10,
                                                    0,
                                                    0,
                                                    null,
                                                    "alice",
                                                    "2026-08-26T09:15:30Z",
                                                    "2026-08-26T09:16:00Z",
                                                    null,
                                                    null)))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .set(
                                                    "spec",
                                                    fixtureJson("POST /v1/ontologies/{id}/migrate")
                                                            .get("spec"))))),
            Map.entry(
                    "ontology().getMigration",
                    Case.of(
                            c -> c.ontology().getMigration(JOB),
                            r -> assertThat(as(r, MigrationJob.class))
                                    .isEqualTo(new MigrationJob(
                                            JOB,
                                            ONT,
                                            WS,
                                            MIGRATION_SPEC,
                                            "failed",
                                            10,
                                            10,
                                            1,
                                            "batch 2: constraint violation",
                                            "alice",
                                            "2026-08-26T09:15:30Z",
                                            "2026-08-26T09:16:00Z",
                                            "2026-08-26T09:15:31Z",
                                            "2026-08-26T09:16:00Z")))),
            // Skills: each field of the service under its own name.
            Map.entry(
                    "skills().getCapabilities",
                    Case.of(c -> c.skills().getCapabilities(), readsSkillFixture("GET /v1/skills/capabilities"))),
            Map.entry(
                    "skills().generate",
                    Case.of(
                                    c -> c.skills()
                                            .generate(new GenerateSkill(
                                                    SkillScope.traces(List.of(TRACE))
                                                            .withUserId("alice")
                                                            .withFocusEntityIds(List.of(ENT1)),
                                                    "book-a-hotel",
                                                    SKILL,
                                                    SkillProcedureFormat.GRAPH)),
                                    r -> assertThat(r).isEqualTo(new GenerateSkillResult(RUN, "extracting", true)))
                            .sent(body -> {
                                var scope = JSON.createObjectNode()
                                        .put("type", "traces")
                                        .put("userId", "alice");
                                scope.putArray("traceIds").add(TRACE.toString());
                                scope.putArray("focusEntityIds").add(ENT1.toString());
                                var expected = JSON.createObjectNode();
                                expected.set("scope", scope);
                                expected.put("nameHint", "book-a-hotel")
                                        .put("skillId", SKILL)
                                        .put("procedureFormat", "graph");
                                assertThat(body).isEqualTo(expected);
                            })),
            Map.entry("skills().getRun", Case.of(c -> c.skills().getRun(RUN), r -> {
                readsSkillFixture("GET /v1/skills/runs/{id}").accept(r);
                assertThat(as(r, SkillRun.class).skillVersionId()).isNull();
            })),
            Map.entry("skills().list", Case.of(c -> c.skills().list(), r -> {
                assertThat(values(r)).isEqualTo(skillFixture("GET /v1/skills").get("skills"));
                assertThat(listOf(r, SkillSummary.class).get(1).driftStaleClaims())
                        .isNull();
                assertThat(listOf(r, SkillSummary.class).get(2))
                        .isEqualTo(new SkillSummary(
                                "sk-run-" + id(83),
                                "cancel-a-booking",
                                "Cancel a hotel booking and confirm the refund.",
                                "in_review",
                                "sv-run-" + id(83),
                                "2026-08-26T09:40:00Z",
                                null,
                                null,
                                null,
                                false,
                                "unknown",
                                null,
                                null));
            })),
            Map.entry("skills().get", Case.of(c -> c.skills().get(SKILL), readsSkillFixture("GET /v1/skills/{id}"))),
            Map.entry(
                    "skills().review",
                    Case.of(
                                    c -> c.skills().review(SKILL, SkillReviewDecision.APPROVE, "Clear and grounded."),
                                    readsSkillFixture("POST /v1/skills/{id}/review"))
                            .sent(body -> assertThat(body)
                                    .isEqualTo(JSON.createObjectNode()
                                            .put("decision", "approve")
                                            .put("feedback", "Clear and grounded.")))),
            Map.entry(
                    "skills().publish",
                    Case.of(c -> c.skills().publish(SKILL), readsSkillFixture("POST /v1/skills/{id}/publish"))),
            Map.entry(
                    "skills().delete",
                    Case.of(c -> c.skills().delete(SKILL), readsSkillFixture("DELETE /v1/skills/{id}"))),
            Map.entry(
                    "skills().listPublished",
                    Case.of(c -> c.skills().listPublished(), readsSkillFixture("GET /v1/skills/published"))),
            // The fixture has no body: the zip's bytes are checked in MemoryClientContractTest.
            Map.entry(
                    "skills().download",
                    Case.of(
                                    c -> c.skills().download(SKILL, SKILL_VERSION),
                                    r -> assertThat((byte[]) r).isEmpty())
                            .query(Map.of("version", SKILL_VERSION))),
            Map.entry(
                    "skills().verify",
                    Case.of(
                                    c -> c.skills().verify(SKILL, SKILL_VERSION),
                                    readsSkillFixture("GET /v1/skills/{id}/verify"))
                            .query(Map.of("version", SKILL_VERSION))),
            Map.entry(
                    "skills().explainProvenance",
                    Case.of(
                                    c -> c.skills().explainProvenance(SKILL, SKILL_VERSION),
                                    readsSkillFixture("GET /v1/skills/{id}/explain-provenance"))
                            .query(Map.of("version", SKILL_VERSION))),
            Map.entry(
                    "skills().getDrift",
                    Case.of(
                                    c -> c.skills().getDrift(SKILL, SKILL_VERSION),
                                    readsSkillFixture("GET /v1/skills/{id}/drift"))
                            .query(Map.of("version", SKILL_VERSION))),
            Map.entry(
                    "skills().getGovernance",
                    Case.of(c -> c.skills().getGovernance(), readsSkillFixture("GET /v1/skills/governance"))),
            Map.entry(
                    "skills().previewEdit",
                    Case.of(
                                    c -> c.skills()
                                            .previewEdit(
                                                    SKILL,
                                                    List.of(
                                                            SkillEditOp.editCriterion(
                                                                    "step-001", "At least three hotels are found."),
                                                            SkillEditOp.reorder("step-002", 2),
                                                            SkillEditOp.retype("step-002", "description"),
                                                            SkillEditOp.remove("step-003")),
                                                    SKILL_VERSION),
                                    r -> {
                                        readsSkillFixture("POST /v1/skills/{id}/edit")
                                                .accept(r);
                                        assertThat(as(r, SkillEditPreview.class).errors())
                                                .isEmpty();
                                    })
                            .sent(body -> {
                                var expected = JSON.createObjectNode();
                                var ops = expected.putArray("ops");
                                ops.addObject()
                                        .put("op", "edit_criterion")
                                        .put("stepId", "step-001")
                                        .put("criterion", "At least three hotels are found.");
                                ops.addObject()
                                        .put("op", "reorder")
                                        .put("stepId", "step-002")
                                        .put("position", 2);
                                ops.addObject()
                                        .put("op", "retype")
                                        .put("stepId", "step-002")
                                        .put("kind", "description");
                                ops.addObject().put("op", "remove").put("stepId", "step-003");
                                expected.put("version", SKILL_VERSION);
                                assertThat(body).isEqualTo(expected);
                            })),
            Map.entry(
                    "skills().commitEdit",
                    Case.of(
                                    c -> c.skills().commitEdit(SKILL, List.of(SkillEditOp.remove("step-003"))),
                                    readsSkillFixture("POST /v1/skills/{id}/edit/commit"))
                            .sent(body -> {
                                var expected = JSON.createObjectNode();
                                expected.putArray("ops")
                                        .addObject()
                                        .put("op", "remove")
                                        .put("stepId", "step-003");
                                assertThat(body).isEqualTo(expected);
                            })),
            Map.entry(
                    "skills().extractSubprocedure",
                    Case.of(
                                    c -> c.skills()
                                            .extractSubprocedure(
                                                    SKILL, List.of("step-001", "step-002"), "search-and-book"),
                                    readsSkillFixture("POST /v1/skills/{id}/extract-subprocedure"))
                            .sent(body -> {
                                var expected = JSON.createObjectNode();
                                expected.putArray("stepIds").add("step-001").add("step-002");
                                expected.put("name", "search-and-book");
                                assertThat(body).isEqualTo(expected);
                            })),

            // Workspace
            Map.entry(
                    "workspace().create",
                    Case.of(
                                    c -> c.workspace().create(new NewWorkspace("travel-agents", 60)),
                                    r -> assertThat(r)
                                            .isEqualTo(new Workspace(
                                                    WS2,
                                                    "travel-agents",
                                                    "pending",
                                                    null,
                                                    null,
                                                    null,
                                                    null,
                                                    null,
                                                    null,
                                                    Instant.parse("2026-08-26T10:15:30Z"))))
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of("name", "travel-agents", "deleteAfterMinutes", 60)))),
            Map.entry(
                    "workspace().list",
                    Case.of(
                            c -> c.workspace().list(),
                            r -> assertThat(listOf(r, Workspace.class))
                                    .containsExactly(
                                            new Workspace(
                                                    WS, "default", "active", null, "owner", "managed", null, null, null,
                                                    null),
                                            new Workspace(
                                                    WS2,
                                                    "travel-agents",
                                                    null,
                                                    null,
                                                    null,
                                                    "external",
                                                    null,
                                                    null,
                                                    null,
                                                    null)))),
            Map.entry(
                    "workspace().get",
                    Case.of(
                            c -> c.workspace().get(),
                            r -> assertThat(r)
                                    .isEqualTo(new Workspace(
                                            WS,
                                            "default",
                                            "error",
                                            "The database did not answer.",
                                            null,
                                            "managed",
                                            null,
                                            T1,
                                            30,
                                            Instant.parse("2026-08-26T10:15:30Z"))))),
            Map.entry(
                    "workspace().rename",
                    Case.of(
                                    c -> c.workspace().rename("travel"),
                                    r -> assertThat(r).isNull())
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of("name", "travel")))),
            Map.entry(
                    "workspace().delete",
                    Case.of(c -> c.workspace().delete(), r -> assertThat(r).isNull())),
            Map.entry(
                    "workspace().provision",
                    Case.of(
                                    c -> c.workspace().provision("Jm9xk2Lr0a8Q"),
                                    r -> assertThat(r).isEqualTo(new ProvisionResult("restoring", false, false, null)))
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of("restoreFromArchive", "Jm9xk2Lr0a8Q")))),
            Map.entry(
                    "workspace().reprovision",
                    Case.of(
                                    c -> c.workspace().reprovision("Jm9xk2Lr0a8Q"),
                                    r -> assertThat(r)
                                            .isEqualTo(new ProvisionResult(
                                                    "provisioning",
                                                    false,
                                                    true,
                                                    "The database is still starting. Call again to continue.")))
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of("restoreFromArchive", "Jm9xk2Lr0a8Q")))),
            Map.entry(
                    "workspace().listArchives",
                    Case.of(
                            c -> c.workspace().listArchives(),
                            r -> assertThat(listOf(r, WorkspaceArchive.class))
                                    .containsExactly(new WorkspaceArchive(
                                            "Jm9xk2Lr0a8Q",
                                            Instant.parse("2026-10-01T03:00:00Z"),
                                            Instant.parse("2026-10-31T03:00:00Z"),
                                            1520,
                                            3410)))),
            Map.entry(
                    "workspace().listMembers",
                    Case.of(
                            c -> c.workspace().listMembers(),
                            r -> assertThat(listOf(r, WorkspaceMember.class))
                                    .containsExactly(
                                            new WorkspaceMember(ALICE, "alice@example.com", "Alice", "owner", T1),
                                            new WorkspaceMember(IVY, null, null, "developer", T2),
                                            new WorkspaceMember(
                                                    "auth0|65f1c2d4e5f6a7b8c9d0e1f3",
                                                    "grace@example.com",
                                                    "Grace",
                                                    null,
                                                    null)))),
            Map.entry(
                    "workspace().inviteMember",
                    Case.of(
                                    c -> c.workspace()
                                            .inviteMember(
                                                    NewInvitation.byEmail("ivy@example.com", InviteRole.DEVELOPER)),
                                    r -> assertThat(r)
                                            .isEqualTo(new MemberInvite(
                                                    "invited",
                                                    invitation(WS, "default", "pending"),
                                                    "inv_3f9a6c0d2b7e4f18a5c1",
                                                    "https://memory.neo4jlabs.com/invite/inv_3f9a6c0d2b7e4f18a5c1")))
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of("email", "ivy@example.com", "role", "developer")))),
            Map.entry(
                    "workspace().removeMember",
                    Case.of(
                            c -> c.workspace().removeMember(IVY),
                            r -> assertThat(r).isNull())),
            Map.entry("workspace().listInvitations", Case.of(c -> c.workspace().listInvitations(), r -> {
                List<WorkspaceInvitation> invitations = listOf(r, WorkspaceInvitation.class);
                assertThat(invitations).extracting(WorkspaceInvitation::id).containsExactly(INV, INV2);
                assertThat(invitations.get(1).email()).isNull();
                assertThat(List.of(
                                invitations.get(1).inviteeUserId(),
                                invitations.get(1).role(),
                                invitations.get(1).status()))
                        .containsExactly(IVY, "viewer", "expired");
            })),
            Map.entry(
                    "workspace().revokeInvitation",
                    Case.of(
                            c -> c.workspace().revokeInvitation(INV),
                            r -> assertThat(r).isNull())),
            Map.entry(
                    "workspace().listMyInvitations",
                    Case.of(
                            c -> c.workspace().listMyInvitations(),
                            r -> assertThat(listOf(r, WorkspaceInvitation.class))
                                    .containsExactly(invitation(WS2, "travel-agents", "pending")))),
            Map.entry(
                    "workspace().acceptInvitation",
                    Case.of(
                            c -> c.workspace().acceptInvitation(INV),
                            r -> assertThat(r).isEqualTo(invitation(WS2, "travel-agents", "accepted")))),
            Map.entry(
                    "workspace().declineInvitation",
                    Case.of(
                            c -> c.workspace().declineInvitation(INV),
                            r -> assertThat(r).isNull())),
            Map.entry(
                    "workspace().leave",
                    Case.of(c -> c.workspace().leave(WS2), r -> assertThat(r).isNull())),
            Map.entry(
                    "workspace().getDatabase",
                    Case.of(
                            c -> c.workspace().getDatabase(),
                            r -> assertThat(r)
                                    .isEqualTo(new DatabaseConfig(
                                            "managed",
                                            null,
                                            new DatabaseConnections(new DatabaseConnection(
                                                    "neo4j+s://abc123.databases.neo4j.io", "neo4j", "ws_rw", null)))))),
            Map.entry(
                    "workspace().switchDatabase",
                    Case.of(
                                    c -> c.workspace().switchDatabase(DatabaseMode.EXTERNAL, EXTERNAL),
                                    r -> assertThat(r)
                                            .isEqualTo(new DatabaseSwitch("managed", "active", true, false, null)))
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of(
                                            "mode",
                                            "external",
                                            "connection",
                                            Map.of(
                                                    "uri",
                                                    "neo4j+s://db.example.com",
                                                    "username",
                                                    "nams",
                                                    "password",
                                                    "external-password",
                                                    "database",
                                                    "memory"))))),
            Map.entry(
                    "workspace().testDatabaseConnection",
                    Case.of(
                                    c -> c.workspace()
                                            .testDatabaseConnection(new ExternalDatabase(
                                                    "neo4j+s://db.example.com", "nams", "external-password")),
                                    r -> assertThat(r).isEqualTo(new ConnectionTestResult(false, "connection failed")))
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of(
                                            "uri",
                                            "neo4j+s://db.example.com",
                                            "username",
                                            "nams",
                                            "password",
                                            "external-password")))),
            Map.entry(
                    "workspace().revealDatabaseCredentials",
                    Case.of(
                            c -> c.workspace().revealDatabaseCredentials(),
                            r -> assertThat(r)
                                    .isEqualTo(new DatabaseConfig(
                                            "external",
                                            new DatabaseConnection(
                                                    "neo4j+s://db.example.com", "memory", "nams", "fixture-password"),
                                            null)))),
            Map.entry(
                    "workspace().getResolutionConfig",
                    Case.of(
                            c -> c.workspace().getResolutionConfig(),
                            r -> assertThat(r).isEqualTo(resolution(0.78, true, 4)))),
            Map.entry(
                    "workspace().setResolutionConfig",
                    Case.of(
                                    c -> c.workspace()
                                            .setResolutionConfig(ResolutionConfig.defaults()
                                                    .withReviewThreshold(0.8)
                                                    .withTopK(25)
                                                    .withCorefMerge(false)
                                                    .withVectorOverfetch(6)),
                                    r -> assertThat(r).isEqualTo(resolution(0.8, false, 6)))
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of(
                                            "review_threshold",
                                            0.8,
                                            "top_k",
                                            25,
                                            "coref_merge",
                                            false,
                                            "vector_overfetch",
                                            6)))),
            Map.entry(
                    "workspace().getRelationsConfig",
                    Case.of(
                            c -> c.workspace().getRelationsConfig(),
                            r -> assertThat(r)
                                    .isEqualTo(new RelationsConfig(
                                            true,
                                            List.of("WORKS_AT", "LOCATED_IN"),
                                            "RELATED_TO",
                                            0.5,
                                            RELATION_DESCRIPTIONS,
                                            List.of("STAYS_AT"),
                                            List.of("WORKS_AT", "LOCATED_IN", "STAYS_AT"))))),
            Map.entry(
                    "workspace().setRelationsConfig",
                    Case.of(
                                    c -> c.workspace()
                                            .setRelationsConfig(new RelationsConfig(
                                                    null,
                                                    List.of("WORKS_AT"),
                                                    null,
                                                    null,
                                                    RELATION_DESCRIPTIONS,
                                                    List.of("STAYS_AT"),
                                                    List.of("WORKS_AT", "STAYS_AT"))),
                                    r -> {
                                        RelationsConfig config = as(r, RelationsConfig.class);
                                        assertThat(config.allowedTypes()).containsExactly("WORKS_AT");
                                        assertThat(config.effectiveAllowedTypes())
                                                .containsExactly("WORKS_AT", "STAYS_AT");
                                    })
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of(
                                            "allowed_types",
                                            List.of("WORKS_AT"),
                                            "custom_descriptions",
                                            RELATION_DESCRIPTIONS)))),
            Map.entry(
                    "reviews().list",
                    Case.of(
                                    c -> c.reviews()
                                            .list(new ListReviews(
                                                    ReviewListStatus.PENDING, ReviewBand.SIMILARITY, 2, 4)),
                                    r -> {
                                        ReviewPage page = as(r, ReviewPage.class);
                                        assertThat(page.pairs()).hasSize(2);
                                        assertThat(page.pairs().get(0))
                                                .isEqualTo(new ReviewPair(
                                                        PAIR,
                                                        ENT4,
                                                        "Alice Smith",
                                                        "PERSON",
                                                        ENT1,
                                                        "Alice",
                                                        "PERSON",
                                                        0.86,
                                                        "fuzzy",
                                                        "Same first name, same trip",
                                                        T1,
                                                        "pending",
                                                        null,
                                                        null,
                                                        null,
                                                        1,
                                                        2));
                                        assertThat(page.truncated()).isTrue();
                                    })
                            .query(Map.of("status", "pending", "band", "similarity", "limit", "2", "offset", "4"))),
            Map.entry("reviews().getStats", Case.of(c -> c.reviews().getStats(), r -> {
                ReviewStats stats = as(r, ReviewStats.class);
                assertThat(stats.counts()).isEqualTo(new ReviewCounts(2, 3, 1, 1, 1, 1));
                assertThat(stats.topTypeConflicts())
                        .containsExactly(new ReviewTypeConflict("PERSON", "ORGANIZATION", 1));
                assertThat(stats.confidenceDistribution()).hasSize(7);
                assertThat(stats.confidenceDistribution().get(0)).isEqualTo(new ReviewConfidenceBucket(0.99, 1));
            })),
            Map.entry(
                    "reviews().decide",
                    Case.of(
                                    c -> c.reviews()
                                            .decide(new DecideReview(
                                                    ENT4, ENT1, ReviewAction.CONFIRM, null, "PERSON", null)),
                                    r -> assertThat(as(r, ReviewDecision.class))
                                            .isEqualTo(
                                                    new ReviewDecision("confirmed", ENT4, ENT1, ENT1, "PERSON", ALICE)))
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of(
                                            "sourceId",
                                            ENT4.toString(),
                                            "targetId",
                                            ENT1.toString(),
                                            "action",
                                            "confirm",
                                            "resolvedType",
                                            "PERSON")))
                            .path("/v1/reviews/" + PAIR + "/decision")),
            Map.entry(
                    "reviews().reopen",
                    Case.of(
                                    c -> c.reviews().reopen(ENT4, ENT1),
                                    r -> assertThat(as(r, ReopenedReview.class))
                                            .isEqualTo(new ReopenedReview("pending", ENT4, ENT1, true)))
                            .sent(body -> assertThat((Object) JSON.convertValue(body, Map.class))
                                    .isEqualTo(Map.of("sourceId", ENT4.toString(), "targetId", ENT1.toString())))
                            .path("/v1/reviews/" + PAIR + "/reopen")));

    /** Asserts that the result is the fixture's body as it is. */
    private static ThrowingConsumer<Object> readsSkillFixture(String operation) {
        return r -> assertThat(values(r)).isEqualTo(skillFixture(operation));
    }

    /**
     * A Skills fixture as the client names its fields: the manifest's {@code $schema} is {@code schema}, and a null
     * or an empty list is left out, as a Skills record holds an absent list as an empty one.
     */
    private static Map<?, ?> skillFixture(String operation) throws JsonProcessingException {
        return as(present(JSON.readValue(OpenApiContract.fixture(operation).body(), Object.class)), Map.class);
    }

    /** The components of a record, and of the records within it, that hold a value. */
    private static Object values(Object value) {
        if (value instanceof Record record) {
            var out = new LinkedHashMap<String, Object>();
            for (var component : record.getClass().getRecordComponents()) {
                try {
                    out.put(component.getName(), values(component.getAccessor().invoke(record)));
                } catch (ReflectiveOperationException e) {
                    throw new LinkageError(e.getMessage(), e);
                }
            }
            return present(out);
        }
        if (value instanceof List<?> list) {
            return list.stream().map(PinnedContractTest::values).toList();
        }
        return value;
    }

    private static Object present(Object value) {
        if (value instanceof Map<?, ?> map) {
            var out = new LinkedHashMap<String, Object>();
            map.forEach((key, item) -> {
                var kept = present(item);
                if (kept != null && !(kept instanceof List<?> list && list.isEmpty())) {
                    out.put("$schema".equals(key) ? "schema" : (String) key, kept);
                }
            });
            return out;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(PinnedContractTest::present).toList();
        }
        return value;
    }

    private static final Map<String, String> MAPPED = OpenApiContract.coverage("java");

    @RegisterExtension
    static final WireMockExtension WIRE_MOCK = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .configureStaticDsl(true)
            .build();

    /** Answers each operation that has a fixture with it; a literal path segment wins over a parameter. */
    @BeforeEach
    void stubEveryFixture() throws Exception {
        try (var files =
                java.nio.file.Files.list(OpenApiContract.contractDirectory().resolve("fixtures"))) {
            for (var file : files.toList()) {
                var node = JSON.readTree(file.toFile());
                var operation = node.get("operation").asText().split(" ", 2);
                var template = operation[1];
                var pattern = template.replaceAll("\\{[^/]+}", "[^/]+");
                var response = aResponse().withStatus(node.get("status").asInt());
                if (!node.get("body").isNull()) {
                    response.withHeader("Content-Type", "application/json")
                            .withBody(node.get("body").toString());
                }
                stubFor(request(operation[0], urlPathMatching(pattern))
                        .atPriority(1
                                + (int) template.chars().filter(ch -> ch == '{').count())
                        .willReturn(response));
            }
        }
    }

    static Stream<String> methods() {
        return CASES.keySet().stream().sorted();
    }

    @Test
    void eachMethodThatCoverageMapsForJavaHasAContractTest() {
        assertThat(CASES.keySet()).containsExactlyInAnyOrderElementsOf(MAPPED.keySet());
    }

    @Test
    void noOntologyMethodIsOneThatCoverageDoesNotMapForJava() {
        var methods = Stream.of(OntologyClient.class.getMethods())
                .map(method -> "ontology()." + method.getName())
                .toList();

        // A method that sends two operations has a case for each, named after its operation.
        var mapped = MAPPED.keySet().stream()
                .map(method -> method.replaceFirst(" \\(.*\\)$", ""))
                .toList();
        assertThat(methods).contains("ontology().get");
        assertThat(methods).filteredOn(method -> !mapped.contains(method)).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("methods")
    void contract(String method) throws Exception {
        check(method, CASES.get(method));
    }

    private static void check(String method, Case c) throws Exception {
        var operation = MAPPED.get(method);
        assertThat(operation)
                .as("coverage.json maps no operation to %s", method)
                .isNotNull();
        var client = MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(WIRE_MOCK.baseUrl() + "/v1")
                .apiKey("nams_contract-test")
                .build());
        final var result = await(c.call().apply(client));

        var requests = WireMock.getAllServeEvents().stream()
                .map(e -> e.getRequest())
                .sorted(java.util.Comparator.comparing(r -> r.getLoggedDate()))
                .toList();
        assertThat(requests).as("%s sent no request", method).isNotEmpty();
        var first = requests.get(0);
        assertThat(OpenApiContract.operationOf(first)).isEqualTo(operation);
        for (var request : requests) {
            assertThat(OpenApiContract.violations(request))
                    .as("%s %s", request.getMethod(), request.getUrl())
                    .isEmpty();
        }
        if (c.sent() != null) {
            c.sent().accept(JSON.readTree(first.getBodyAsString()));
        }
        if (c.query() != null) {
            var query = new java.util.HashMap<String, String>();
            first.getQueryParams().forEach((name, values) -> query.put(name, values.firstValue()));
            assertThat(query).isEqualTo(c.query());
        }
        if (c.path() != null) {
            assertThat(first.getUrl()).isEqualTo(c.path());
        }

        var fixture = OpenApiContract.fixture(operation);
        assertThat(OpenApiContract.responseViolations(operation, fixture.status(), fixture.body()))
                .isEmpty();
        c.maps().accept(result);
    }

    private static MemoryClient restClient() {
        return MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(WIRE_MOCK.baseUrl() + "/v1")
                .apiKey("nams_contract-test")
                .build());
    }

    private static List<com.github.tomakehurst.wiremock.verification.LoggedRequest> requests() {
        return WireMock.getAllServeEvents().stream().map(e -> e.getRequest()).toList();
    }

    @Test
    void reviewsListWithoutALimitIsNotTruncatedBelowTheDefaultOf50() throws Exception {
        var page = await(restClient().reviews().list());

        assertThat(requests())
                .singleElement()
                .satisfies(r -> assertThat(r.getQueryParams()).isEmpty());
        assertThat(page.pairs()).hasSize(2);
        assertThat(page.truncated()).isFalse();
    }

    @ParameterizedTest
    @MethodSource("reviewActionFields")
    void reviewsDecideSendsEachActionWithItsOwnField(DecideReview decision, String field, String value)
            throws Exception {
        await(restClient().reviews().decide(decision));

        assertThat(requests()).hasSize(1);
        var request = requests().get(0);
        assertThat(OpenApiContract.violations(request)).isEmpty();
        assertThat(request.getUrl()).isEqualTo("/v1/reviews/" + PAIR + "/decision");
        assertThat((Object) JSON.convertValue(JSON.readTree(request.getBodyAsString()), Map.class))
                .isEqualTo(Map.of(
                        "sourceId",
                        ENT4.toString(),
                        "targetId",
                        ENT1.toString(),
                        "action",
                        decision.action().wireValue(),
                        field,
                        value));
    }

    static Stream<Arguments> reviewActionFields() {
        return Stream.of(
                Arguments.of(
                        new DecideReview(ENT4, ENT1, ReviewAction.MERGE_INTO, ENT3, null, null),
                        "mergeInto",
                        ENT3.toString()),
                Arguments.of(
                        new DecideReview(ENT4, ENT1, ReviewAction.SKIP, null, null, "Could be either"),
                        "skipReason",
                        "Could be either"));
    }

    @Test
    void getConversationWithoutALimitIsNotTruncatedBelowTheDefaultOf50() throws Exception {
        var history = await(restClient().shortTerm().getConversation(CONV));

        assertThat(requests())
                .singleElement()
                .satisfies(r -> assertThat(r.getQueryParams()).isEmpty());
        assertThat(history.truncated()).isFalse();
    }

    /** The coverage manifest maps {@code POST /v1/reasoning/steps} to {@code reasoning().recordStep}. */
    @Test
    void addStepSendsTheStepUnderItsTrace() throws Exception {
        var step = await(restClient()
                .reasoning()
                .addStep(TRACE, new NewReasoningStep("Look up hotels", "search_hotels", "Found 3 hotels")));

        assertThat(requests()).singleElement().satisfies(r -> {
            assertThat(OpenApiContract.operationOf(r)).isEqualTo("POST /v1/reasoning/steps");
            assertThat(OpenApiContract.violations(r)).isEmpty();
            assertThat(JSON.readTree(r.getBodyAsString()))
                    .isEqualTo(JSON.createObjectNode()
                            .put("traceId", TRACE.toString())
                            .put("reasoning", "Look up hotels")
                            .put("actionTaken", "search_hotels")
                            .put("result", "Found 3 hotels"));
        });
        assertThat(step)
                .usingRecursiveComparison()
                .isEqualTo(new ReasoningStep(
                        STEP,
                        TRACE,
                        1,
                        "Look up hotels",
                        "search_hotels",
                        "Found 3 hotels",
                        List.of(),
                        CONV,
                        null,
                        null));
    }

    @Test
    void mergeDuplicateEntitiesMergesAndReturnsTheEntityThatRemains() throws Exception {
        var entity = await(restClient().longTerm().mergeDuplicateEntities(ENT2, ENT1));

        assertThat(requests()).singleElement().satisfies(r -> {
            assertThat(OpenApiContract.operationOf(r)).isEqualTo("POST /v1/entities/{id}/merge");
            assertThat(r.getUrl()).isEqualTo("/v1/entities/" + ENT2 + "/merge");
            assertThat(JSON.readTree(r.getBodyAsString()))
                    .isEqualTo(JSON.createObjectNode().put("targetId", ENT1.toString()));
            assertThat(OpenApiContract.violations(r)).isEmpty();
        });
        assertThat(List.of(entity.id(), entity.name(), entity.type())).containsExactly(ENT1, "Alice", "PERSON");
    }

    /** NAMS may resolve the target to its canonical entity: the PUT names that one. */
    @Test
    void mergeDuplicateEntitiesNamesTheEntityThatRemainsWithAPut() throws Exception {
        var target = ENT3;

        var entity = await(restClient().longTerm().mergeDuplicateEntities(ENT2, target, "Alice Smith"));

        var sent = WireMock.getAllServeEvents().stream()
                .map(e -> e.getRequest())
                .sorted(java.util.Comparator.comparing(r -> r.getLoggedDate()))
                .toList();
        assertThat(sent)
                .extracting(OpenApiContract::operationOf)
                .containsExactly("POST /v1/entities/{id}/merge", "PUT /v1/entities/{id}");
        assertThat(JSON.readTree(sent.get(0).getBodyAsString()))
                .isEqualTo(JSON.createObjectNode().put("targetId", target.toString()));
        assertThat(sent.get(1).getUrl()).isEqualTo("/v1/entities/" + ENT1);
        assertThat(JSON.readTree(sent.get(1).getBodyAsString()))
                .isEqualTo(JSON.createObjectNode().put("name", "Alice Smith"));
        assertThat(sent)
                .allSatisfy(r -> assertThat(OpenApiContract.violations(r)).isEmpty());
        assertThat(List.of(entity.id(), entity.name())).containsExactly(ENT1, "Alice Smith");
    }

    /** The session's route takes no user; {@code POST /v1/messages/search} takes both. */
    @Test
    void searchMessagesWithASessionAndAUserSearchesThroughMessagesSearch() throws Exception {
        var messages =
                await(restClient().shortTerm().searchMessages(new MessageSearch("hotels", CONV, 5, null, "alice")));

        assertThat(requests()).singleElement().satisfies(r -> {
            assertThat(OpenApiContract.operationOf(r)).isEqualTo("POST /v1/messages/search");
            assertThat(OpenApiContract.violations(r)).isEmpty();
            assertThat(JSON.readTree(r.getBodyAsString()))
                    .isEqualTo(JSON.createObjectNode()
                            .put("query", "hotels")
                            .put("limit", 5)
                            .put("conversationId", CONV.toString())
                            .put("userId", "alice"));
        });
        assertThat(messages.get(0).id()).isEqualTo(MSG1);
    }

    @Test
    void listTracesWithoutALimitSendsNone() throws Exception {
        var page = await(restClient().reasoning().listTraces(new ListTraces(null, null, null, null)));

        assertThat(requests())
                .singleElement()
                .satisfies(r -> assertThat(r.getQueryParams()).isEmpty());
        assertThat(page.traces()).hasSize(1);
    }

    @Test
    void getEntityGraphReadsTheTruncatedThatNamsSendsBelowItsDefaultOf250() throws Exception {
        var graph = await(restClient().longTerm().getEntityGraph(new GetEntityGraph(null)));

        assertThat(requests())
                .singleElement()
                .satisfies(r -> assertThat(r.getQueryParams()).isEmpty());
        assertThat(graph.nodes()).hasSize(2);
        assertThat(graph.truncated()).isTrue();
    }

    /** The service takes a confidence above 0 and at most 1. */
    @ParameterizedTest
    @ValueSource(doubles = {0, -0.5, 1.5})
    void addRelationshipRefusesAConfidenceOutsideTheRangeOfNamsBeforeAnyRequest(double confidence) {
        var longTerm = restClient().longTerm();
        var relationship = new NewRelationship(ENT1, ENT2, "VISITED", confidence, Map.of(), null);

        assertThat(catchThrowable(() -> longTerm.addRelationship(relationship)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("confidence must be above 0 and at most 1");
        assertThat(requests()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, -0.5, 1.5})
    void bulkAddRelationshipsRefusesAnItemWithAConfidenceOutsideTheRangeOfNamsBeforeAnyRequest(double confidence) {
        var longTerm = restClient().longTerm();
        var relationships = List.of(
                new NewRelationship(ENT1, ENT2, "VISITED", 0.8, Map.of(), null),
                new NewRelationship(ENT1, ENT3, "admires", confidence, Map.of(), null));

        assertThat(catchThrowable(() -> longTerm.bulkAddRelationships(relationships)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("confidence must be above 0 and at most 1");
        assertThat(requests()).isEmpty();
    }

    @Test
    void aConfidenceOf1AndOneJustAbove0AreSent() throws Exception {
        var longTerm = restClient().longTerm();

        await(longTerm.addRelationship(new NewRelationship(ENT1, ENT2, "VISITED", 1.0, Map.of(), null)));
        await(longTerm.bulkAddRelationships(List.of(
                new NewRelationship(ENT1, ENT2, "VISITED", 1.0, Map.of(), null),
                new NewRelationship(ENT1, ENT3, "admires", 0.001, Map.of(), null))));

        var sent = requests().stream()
                .sorted(Comparator.comparing(r -> r.getLoggedDate()))
                .toList();
        var bodies = new ArrayList<JsonNode>();
        for (var request : sent) {
            assertThat(OpenApiContract.violations(request)).isEmpty();
            bodies.add(JSON.readTree(request.getBodyAsString()));
        }
        assertThat(bodies)
                .containsExactly(
                        relationship(ENT2, "VISITED", 1.0),
                        JSON.createObjectNode()
                                .set(
                                        "relationships",
                                        JSON.createArrayNode()
                                                .add(relationship(ENT2, "VISITED", 1.0))
                                                .add(relationship(ENT3, "admires", 0.001))));
    }

    private static ObjectNode relationship(UUID target, String type, double confidence) {
        return JSON.createObjectNode()
                .put("sourceId", ENT1.toString())
                .put("targetId", target.toString())
                .put("relationshipType", type)
                .put("confidence", confidence);
    }
}
