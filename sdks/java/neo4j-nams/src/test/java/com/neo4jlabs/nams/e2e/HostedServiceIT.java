package com.neo4jlabs.nams.e2e;

import static com.neo4jlabs.nams.MemoryClient.await;
import static com.neo4jlabs.nams.conversation.MessageRole.ASSISTANT;
import static com.neo4jlabs.nams.conversation.MessageRole.USER;
import static com.neo4jlabs.nams.conversation.NewMessage.assistant;
import static com.neo4jlabs.nams.conversation.NewMessage.user;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ConversationPurge;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.conversation.SessionInfo;
import com.neo4jlabs.nams.e2e.assertions.ConversationAssert;
import com.neo4jlabs.nams.e2e.assertions.ConversationContextAssert;
import com.neo4jlabs.nams.e2e.assertions.MessageAssert;
import com.neo4jlabs.nams.entity.BulkEntityOutcome;
import com.neo4jlabs.nams.entity.Entity;
import com.neo4jlabs.nams.entity.EntityGraph;
import com.neo4jlabs.nams.entity.EntityGraphNode;
import com.neo4jlabs.nams.entity.EntityLookup;
import com.neo4jlabs.nams.entity.EntityPage;
import com.neo4jlabs.nams.entity.EntityRelationship;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.entity.EntitySort;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.entity.GetEntityGraph;
import com.neo4jlabs.nams.entity.GraphExpansion;
import com.neo4jlabs.nams.entity.ListEntities;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.entity.NewRelationship;
import com.neo4jlabs.nams.entity.RelatedEntityLookup;
import com.neo4jlabs.nams.entity.SortOrder;
import com.neo4jlabs.nams.exception.AuthenticationException;
import com.neo4jlabs.nams.exception.ForbiddenException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.ontology.DomainInfo;
import com.neo4jlabs.nams.ontology.EntityTypeDef;
import com.neo4jlabs.nams.ontology.ImportDocument;
import com.neo4jlabs.nams.ontology.NewOntologyRevision;
import com.neo4jlabs.nams.ontology.OntologyDocument;
import com.neo4jlabs.nams.ontology.OntologySummary;
import com.neo4jlabs.nams.ontology.OntologyVersion;
import com.neo4jlabs.nams.ontology.PendingType;
import com.neo4jlabs.nams.reasoning.ListTraces;
import com.neo4jlabs.nams.reasoning.NewAgentStep;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import com.neo4jlabs.nams.reasoning.NewReasoningTrace;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.reasoning.ReasoningTrace;
import com.neo4jlabs.nams.reasoning.StepMatch;
import com.neo4jlabs.nams.reasoning.StepSearch;
import com.neo4jlabs.nams.reasoning.ToolCall;
import com.neo4jlabs.nams.reasoning.ToolCallStatus;
import com.neo4jlabs.nams.reasoning.ToolStats;
import com.neo4jlabs.nams.reasoning.TraceCompletion;
import com.neo4jlabs.nams.reasoning.TraceSearch;
import com.neo4jlabs.nams.review.ListReviews;
import com.neo4jlabs.nams.review.ReopenedReview;
import com.neo4jlabs.nams.review.ReviewAction;
import com.neo4jlabs.nams.review.ReviewBand;
import com.neo4jlabs.nams.review.ReviewListStatus;
import com.neo4jlabs.nams.skill.SkillEditOp;
import com.neo4jlabs.nams.skill.SkillReviewDecision;
import com.neo4jlabs.nams.skill.SkillScope;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Focused end-to-end tests against the live hosted Neo4j Agent Memory Service.
 *
 * <p>
 * The suite exercises the REST-mapped workflows of each namespace. Maven Failsafe
 * discovers it
 * during {@code verify}. Each workflow creates uniquely identified data and owns all state it
 * uses. Workflows are
 * parallel-safe but run sequentially by default.
 *
 * <p>
 * There is deliberately no cleanup harness or provenance tagging. Conversation
 * deletion is a
 * scenario in its own right, not teardown for other scenarios.
 */
@Timeout(value = 30, unit = SECONDS)
class HostedServiceIT {
    private static final Optional<String> SKIP_REASON = E2EEnvironment.skipReason(System::getenv);
    /**
     * What NAMS's worker writes, such as a step's embedding, can be minutes late on NAMS dev under load. A test that
     * waits on it skips after this long.
     */
    private static final Duration WORKER_WAIT = Duration.ofSeconds(60);

    @BeforeEach
    void requireEndpointAndKey() {
        assumeTrue(SKIP_REASON.isEmpty(), SKIP_REASON.orElse(""));
    }

    @Test
    void createsAndListsConversation() {
        var userId = uniqueUserId();
        var client = client();

        var created = await(client.shortTerm().createConversation(new CreateConversation(userId)));

        ConversationAssert.assertThat(created).hasId().hasUserId(userId);

        var conversations = await(client.shortTerm().listConversations(new ListConversations(200, null)));

        assertThat(conversations.conversations()).extracting(Conversation::id).contains(created.id());

        await(client.deleteUserMemory(userId));
    }

    @Test
    void pagesConversationsWithTheCursorThatTheServiceReturns() {
        var userId = uniqueUserId();
        var client = client();
        var first = await(client.shortTerm().createConversation(new CreateConversation(userId)));
        var second = await(client.shortTerm().createConversation(new CreateConversation(userId)));

        var page = await(client.shortTerm().listConversations(new ListConversations(1, userId)));
        assertThat(page.getNextCursor()).isPresent();
        var next = await(client.shortTerm().listConversations(new ListConversations(1, userId, page.nextCursor())));

        assertThat(List.of(page.conversations(), next.conversations()))
                .flatExtracting(conversations ->
                        conversations.stream().map(Conversation::id).toList())
                .containsExactlyInAnyOrder(first.id(), second.id());
        await(client.deleteUserMemory(userId));
    }

    @Test
    void reportsAHistoryCutOffAtItsLimit() {
        var userId = uniqueUserId();
        var client = client();
        var created = await(client.shortTerm().createConversation(new CreateConversation(userId)));
        for (var content : List.of("one", "two", "three")) {
            await(client.shortTerm().addMessage(created.id(), user(content)));
        }

        var history = await(client.shortTerm().getConversation(created.id(), 2));

        assertThat(history.messages()).extracting(Message::content).containsExactly("two", "three");
        assertThat(history.truncated()).isTrue();
        await(client.deleteUserMemory(userId));
    }

    @Test
    void retrievesConversationAndRoundTripsMessagesAndContext() {
        var userId = uniqueUserId();
        var marker = UUID.randomUUID().toString();
        var client = client();
        var created = await(client.shortTerm().createConversation(new CreateConversation(userId)));

        var conversation = await(client.shortTerm().getConversationMetadata(created.id()));

        ConversationAssert.assertThat(conversation).hasId(created.id()).hasUserId(userId);

        var firstUser = await(conversation.addMessages(List.of(user("java e2e user " + marker))))
                .get(0);
        var firstAssistant = await(conversation.addMessage(assistant("java e2e assistant " + marker)));
        var exchange = await(conversation.addMessages(List.of(
                user("java e2e follow-up user " + marker), assistant("java e2e follow-up assistant " + marker))));

        assertThat(exchange).extracting(Message::role).containsExactly(USER, ASSISTANT);

        MessageAssert.assertThat(firstUser).hasId().hasRole(USER).hasContent("java e2e user " + marker);
        MessageAssert.assertThat(firstAssistant).hasId().hasRole(ASSISTANT).hasContent("java e2e assistant " + marker);

        assertThat(await(conversation.messages()))
                .extracting(Message::id)
                .contains(firstUser.id(), firstAssistant.id());

        var context = await(conversation.context());

        ConversationContextAssert.assertThat(context)
                .hasThreeTiers()
                .containsRecentMessages(firstUser.id(), firstAssistant.id());

        await(client.deleteUserMemory(userId));
    }

    @Test
    void deletesConversation() {
        var client = client();
        var created = await(client.shortTerm().createConversation(new CreateConversation(uniqueUserId())));

        assertThatCode(() -> await(created.delete())).doesNotThrowAnyException();
    }

    @Test
    void readsTheExtractionStatusOfEachMessage() {
        var client = client();
        var created = await(client.shortTerm().createConversation(new CreateConversation(uniqueUserId())));
        var message = await(client.shortTerm().addMessage(created.id(), user("Alice moved to Zermatt.")));

        var status = await(client.shortTerm().getExtractionStatus(created.id()));

        assertThat(status.messages()).singleElement().satisfies(read -> {
            assertThat(read.id()).isEqualTo(message.id());
            assertThat(read.status()).isNotNull();
            assertThat(status.summary()).isEqualTo(Map.of(read.status().wireValue(), 1L));
        });
        await(created.delete());
    }

    @Test
    void deletesConversationWithAPurgeOfWhatWasExtractedOnlyFromIt() {
        var client = client();
        var created = await(client.shortTerm().createConversation(new CreateConversation(uniqueUserId())));
        await(client.shortTerm().addMessage(created.id(), user("Alice moved to Zermatt.")));

        var purged = await(client.shortTerm().deleteConversation(created.id(), ConversationPurge.EXTRACTED));

        assertThat(purged.entities()).isNotNegative();
        assertThat(purged.relationships()).isNotNegative();
        assertThat(purged.aliases()).isNotNegative();
    }

    @Test
    void supportsMemorySkillPrimitivesAndReasoningTrace() {
        var marker = UUID.randomUUID().toString();
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));

        assertThat(conversation.userId()).isEmpty();

        var priorEntities = await(client.longTerm().searchEntities(new EntitySearch(marker, null, 10, null)));
        assertThatThrownBy(priorEntities::clear).isInstanceOf(UnsupportedOperationException.class);

        var firstUser = await(conversation.addMessages(List.of(user("first user " + marker))))
                .get(0);
        var firstAssistant = await(conversation.addMessage(assistant("first assistant " + marker)));
        var exchange = await(
                conversation.addMessages(List.of(user("next user " + marker), assistant("next assistant " + marker))));

        assertThat(exchange).extracting(Message::role).containsExactly(USER, ASSISTANT);

        var step = await(conversation.recordStep(new NewAgentStep(
                "Application supplied reasoning " + marker, "Search prior entities", "Search completed")));

        var call = await(
                step.recordToolCall(NewToolCall.builder("memory_search_entities", "{\"query\":\"" + marker + "\"}")
                        .output("{\"entities\":[]}")
                        .status(ToolCallStatus.SUCCESS)
                        .duration(Duration.ofMillis(25))
                        .build()));

        assertThat(call.stepId()).isEqualTo(step.id());
        assertThat(call.input()).contains(marker);
        assertThat(call.duration()).isEqualTo(Duration.ofMillis(25));
        assertThat(call.getDuration()).contains(Duration.ofMillis(25));

        var trace = await(conversation.trace());

        assertThat(trace.conversationId()).isEqualTo(conversation.id());
        assertThat(trace.steps()).contains(step);
        assertThat(trace.toolCalls(step)).contains(call);

        var explanation = await(step.explanation());

        assertThat(explanation.step()).isEqualTo(step);
        assertThat(explanation.toolCalls()).contains(call);
        assertThat(explanation.influencedEntities()).isNotNull();

        assertThat(await(conversation.messages()))
                .extracting(Message::id)
                .contains(
                        firstUser.id(),
                        firstAssistant.id(),
                        exchange.get(0).id(),
                        exchange.get(1).id());

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void countsTheCallsOfOneTool() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var tool = "e2e_tool_" + UUID.randomUUID().toString().substring(0, 8);
        var step = await(conversation.recordStep(new NewAgentStep("r", tool)));
        await(step.recordToolCall(NewToolCall.builder(tool, "{\"q\":1}")
                .duration(Duration.ofMillis(100))
                .build()));
        await(step.recordToolCall(NewToolCall.builder(tool, "{\"q\":2}")
                .status(ToolCallStatus.FAILURE)
                .duration(Duration.ofMillis(300))
                .build()));

        var stats = await(client.reasoning().getToolStats(tool));

        assertThat(stats).singleElement().satisfies(s -> {
            assertThat(s).isEqualTo(new ToolStats(tool, 2, 1, 1, 0.5, 200.0, s.lastUsedAt()));
            assertThat(s.getLastUsedAt()).isPresent();
        });
        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void connectsAndCloses() {
        var client = client();

        assertThatCode(() -> await(client.connect())).doesNotThrowAnyException();
        assertThat(await(client.close())).isNull();
    }

    @Test
    @Timeout(value = 300, unit = SECONDS)
    void clearAllDataDeletesTheConversationsAndEntitiesOfTheWorkspace() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(uniqueUserId())));
        await(conversation.addMessage(user("Find hotels in Zermatt")));
        var entity = await(client.longTerm()
                .addEntity(new NewEntity("Clear-All-Data-" + conversation.id(), "concept", null, null)));

        assertThat(await(client.clearAllData())).isNull();

        assertThatThrownBy(() -> await(client.shortTerm().getConversationMetadata(conversation.id())))
                .isInstanceOfSatisfying(
                        MemoryServiceException.class,
                        failure -> assertThat(failure.statusCode()).isEqualTo(404));
        assertThatThrownBy(() -> await(client.longTerm().getEntity(entity.id(), null)))
                .isInstanceOfSatisfying(
                        MemoryServiceException.class,
                        failure -> assertThat(failure.statusCode()).isEqualTo(404));
    }

    @Test
    void readsAConversationOldestFirstAndClearsItsSession() {
        var userId = uniqueUserId();
        var marker = UUID.randomUUID().toString();
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(userId)));
        var first = await(conversation.addMessage(user("first " + marker)));
        var second = await(conversation.addMessage(assistant("second " + marker)));

        var history = await(client.shortTerm().getConversation(conversation.id()));

        assertThat(history.conversation().id()).isEqualTo(conversation.id());
        assertThat(history.messages()).extracting(Message::id).containsExactly(first.id(), second.id());
        assertThat(await(client.shortTerm().getConversation(conversation.id(), 1))
                        .messages())
                .extracting(Message::id)
                .containsExactly(second.id());
        assertThat(await(client.shortTerm().listSessions(200)))
                .extracting(SessionInfo::sessionId)
                .contains(conversation.id());
        assertThat(await(
                        client.shortTerm().searchMessages(new MessageSearch(marker, conversation.id(), 5, null, null))))
                .isNotNull();
        assertThat(await(client.shortTerm().getObservations(conversation.id(), 5)))
                .isNotNull();
        assertThat(await(client.shortTerm().getReflections(conversation.id()))).isNotNull();

        assertThatCode(() -> await(client.shortTerm().clearSession(conversation.id())))
                .doesNotThrowAnyException();
        await(client.deleteUserMemory(userId));
    }

    @Test
    void managesEntitiesTheirRelationshipsAndTheGraph() {
        var marker = UUID.randomUUID().toString();
        var client = client();
        var longTerm = client.longTerm();
        var acme = await(longTerm.addEntity(new NewEntity("Acme " + marker, "organization", "A company", null)));
        var alice = await(longTerm.addEntity(new NewEntity("Alice " + marker, "person", null, null)));
        try {
            assertThat(await(longTerm.getEntity(acme.id(), null)).name()).isEqualTo(acme.name());
            assertThat(await(longTerm.getEntityByName(new EntityLookup(acme.name(), null, null))))
                    .isPresent();
            assertThat(await(longTerm.listEntities(new ListEntities("organization", 200, null))))
                    .isNotNull();
            var since = Instant.now().minus(Duration.ofMinutes(10));
            var page1 = await(longTerm.listEntities(
                    new ListEntities(null, 1, null, EntitySort.NAME, SortOrder.ASC, null, since, null)));
            assertThat(page1.entities()).hasSize(1);
            assertThat(page1.nextCursor()).isNotNull();
            var page2 = await(longTerm.listEntities(
                    new ListEntities(null, 1, null, EntitySort.NAME, SortOrder.ASC, page1.nextCursor(), since, null)));
            assertThat(page2.entities()).hasSize(1);
            assertThat(page2.entities().get(0).id())
                    .isNotEqualTo(page1.entities().get(0).id());
            var before = Instant.parse("2000-01-01T00:00:00Z");
            assertThat(await(longTerm.listEntities(new ListEntities(null, null, null, null, null, null, null, before))))
                    .isEqualTo(new EntityPage(List.of(), null));

            assertThat(await(longTerm.getEntityHistory(acme.id(), null)).entityId())
                    .isEqualTo(acme.id());

            var renamed = await(longTerm.updateEntity(acme.id(), new EntityUpdate("Acme Corp " + marker, null)));
            assertThat(renamed.id()).isEqualTo(acme.id());
            assertThat(renamed.name()).isEqualTo("Acme Corp " + marker);
            var feedback = await(longTerm.setEntityFeedback(acme.id(), 0.9, true));
            assertThat(feedback.updated()).isTrue();

            var relationship = await(longTerm.addRelationship(
                    new NewRelationship(alice.id(), acme.id(), "WORKS_AT", 0.75, Map.of(), null)));
            assertThat(relationship.sourceId()).isEqualTo(alice.id());
            assertThat(relationship.targetId()).isEqualTo(acme.id());
            assertThat(relationship.created()).isTrue();
            assertThat(relationship.confidence()).isEqualTo(0.75);
            assertThat(await(longTerm.getEntity(alice.id(), null)).relationships())
                    .filteredOn(r -> acme.id().equals(r.targetId()))
                    .extracting(EntityRelationship::direction)
                    .containsExactly("out");
            assertThat(await(longTerm.getEntityGraph(new GetEntityGraph(null))).edges())
                    .anyMatch(e -> e.source().equals(alice.id()) && e.target().equals(acme.id()));
            var graph = await(longTerm.getEntityGraph(new GetEntityGraph(1, null)));
            assertThat(graph.nodes()).hasSize(1);
            assertThat(graph.truncated()).isTrue();
            var people = await(longTerm.getEntityGraph(new GetEntityGraph(
                    null, null, "PERSON", since, Instant.now().plus(Duration.ofMinutes(10)))));
            assertThat(people.nodes()).extracting(EntityGraphNode::id).contains(alice.id());
            assertThat(people.nodes())
                    .allSatisfy(node -> assertThat(node.type()).isEqualToIgnoringCase("person"));
            assertThat(await(longTerm.getEntityGraph(new GetEntityGraph(null, null, null, null, before))))
                    .isEqualTo(new EntityGraph(List.of(), List.of(), false));
            assertThat(await(client.reasoning().getEntityProvenance(acme.id())).entityId())
                    .isEqualTo(acme.id());
        } finally {
            await(longTerm.deleteEntity(alice.id()));
            await(longTerm.deleteEntity(acme.id()));
        }
    }

    @Test
    void findsAnEntityOneHopAwayWithAndWithoutItsRelationshipType() {
        var longTerm = client().longTerm();
        var alice = await(longTerm.addEntity(new NewEntity("TCK Related " + UUID.randomUUID(), "person", null, null)));
        var acme = await(
                longTerm.addEntity(new NewEntity("TCK Employer " + UUID.randomUUID(), "organization", null, null)));
        try {
            assertThat(acme.id()).isNotEqualTo(alice.id());
            var added = await(longTerm.addRelationship(
                    new NewRelationship(alice.id(), acme.id(), "WORKS_AT", null, Map.of(), null)));

            for (String relationshipType : Arrays.asList(null, added.relationshipType())) {
                var related = await(longTerm.getRelatedEntities(
                        new RelatedEntityLookup(alice.id(), relationshipType, 1, null, null)));

                assertThat(related.entities())
                        .singleElement()
                        .satisfies(entity -> assertThat(List.of(
                                        entity.entity().id(), entity.entity().name(), entity.hops()))
                                .containsExactly(acme.id(), acme.name(), 1));
                assertThat(related.truncated()).isFalse();
            }
        } finally {
            await(longTerm.deleteEntity(alice.id()));
            await(longTerm.deleteEntity(acme.id()));
        }
    }

    @Test
    void expandsAnEntityToANeighbourWithThePropertiesItWasCreatedWith() {
        var longTerm = client().longTerm();
        var alice = await(longTerm.addEntity(new NewEntity("TCK Expand " + UUID.randomUUID(), "person", null, null)));
        var acme = await(longTerm.addEntity(new NewEntity(
                "TCK Neighbour " + UUID.randomUUID(), "organization", null, Map.of("home_town", "Bern"), null)));
        try {
            assertThat(acme.id()).isNotEqualTo(alice.id());
            await(longTerm.addRelationship(
                    new NewRelationship(alice.id(), acme.id(), "WORKS_AT", null, Map.of(), null)));

            var graph = await(longTerm.expandGraph(new GraphExpansion(alice.id().toString(), null, 1, null)));

            assertThat(graph.nodes()).singleElement().satisfies(node -> {
                assertThat(node.id()).isEqualTo(acme.id().toString());
                assertThat(node.properties()).containsEntry("home_town", "Bern");
            });
            assertThat(graph.edges())
                    .anySatisfy(edge -> assertThat(List.of(edge.sourceId(), edge.targetId()))
                            .containsExactly(alice.id().toString(), acme.id().toString()));
            assertThat(List.of(graph.truncated(), graph.total(), graph.shown())).containsExactly(false, 1, 1);
        } finally {
            await(longTerm.deleteEntity(alice.id()));
            await(longTerm.deleteEntity(acme.id()));
        }
    }

    @Test
    void bulkAddsEntitiesAndReportsTheOneTheServiceRefuses() {
        var longTerm = client().longTerm();

        var result = await(longTerm.bulkAddEntities(List.of(
                new NewEntity("TCK Bulk " + UUID.randomUUID(), "person", null, null),
                new NewEntity(
                        "TCK Bulk Org " + UUID.randomUUID(), "organization", null, Map.of("home_town", "Bern"), null),
                new NewEntity(" ", "concept", null, null))));
        try {
            assertThat(List.of(result.created(), result.merged(), result.reviewPending(), result.failed()))
                    .containsExactly(2, 0, 0, 1);
            assertThat(result.results()).extracting(BulkEntityOutcome::index).containsExactly(0, 1, 2);
            assertThat(result.results().subList(0, 2))
                    .extracting(BulkEntityOutcome::resolution)
                    .containsExactly("created", "created");
            assertThat(result.results().get(0).id())
                    .isNotEqualTo(result.results().get(1).id());
            assertThat(result.results().get(2).getId()).isEmpty();
            assertThat(result.results().get(2).getError()).isPresent();
        } finally {
            for (var outcome : result.results()) {
                if (outcome.id() != null) {
                    await(longTerm.deleteEntity(outcome.id()));
                }
            }
        }
    }

    @Test
    void decidesAndReopensAPairThatTheResolverQueuedForReview() {
        var longTerm = client().longTerm();
        var reviews = client().reviews();
        // A same-name Entity of another type is queued for review rather than merged, and the queue lists a pair
        // only while its two Entities share a neighbour.
        var name = "TCK Review " + UUID.randomUUID();
        var target = await(longTerm.addEntity(new NewEntity(name, "organization", null, null)));
        var neighbour = await(
                longTerm.addEntity(new NewEntity("TCK Review Neighbour " + UUID.randomUUID(), "person", null, null)));
        UUID sourceId = null;
        try {
            await(longTerm.addRelationship(
                    new NewRelationship(neighbour.id(), target.id(), "WORKS_AT", null, Map.of(), null)));
            var added = await(longTerm.bulkAddEntities(List.of(new NewEntity(name, "location", null, null))));
            sourceId = added.results().get(0).id();
            assertThat(sourceId).isNotNull();
            assertThat(List.of(
                            added.results().get(0).resolution(),
                            added.results().get(0).getDuplicateOf()))
                    .containsExactly("review_pending", Optional.of(target.id()));
            await(longTerm.addRelationship(
                    new NewRelationship(neighbour.id(), sourceId, "WORKS_AT", null, Map.of(), null)));
            final var source = sourceId;

            var page = await(reviews.list(new ListReviews(null, ReviewBand.TYPE_CONFLICT, 200, null)));
            assertThat(page.pairs())
                    .filteredOn(pair ->
                            pair.sourceId().equals(source) && pair.targetId().equals(target.id()))
                    .singleElement()
                    .satisfies(pair -> assertThat(List.of(pair.sourceName(), pair.targetName(), pair.status()))
                            .containsExactly(name, name, "pending"));
            assertThat(await(reviews.getStats()).counts().pendingTypeConflict()).isPositive();

            var confirmed = await(reviews.decide(source, target.id(), ReviewAction.CONFIRM));
            assertThat(List.of(confirmed.status(), confirmed.getMergedInto()))
                    .containsExactly("confirmed", Optional.of(target.id()));
            assertThat(await(reviews.reopen(source, target.id())))
                    .isEqualTo(new ReopenedReview("pending", source, target.id(), true));

            assertThat(await(reviews.decide(source, target.id(), ReviewAction.REJECT))
                            .status())
                    .isEqualTo("rejected");
            assertThat(await(reviews.list(new ListReviews(ReviewListStatus.DECIDED, null, 200, null)))
                            .pairs())
                    .anySatisfy(pair -> assertThat(List.of(pair.sourceId(), pair.targetId(), pair.status()))
                            .containsExactly(source, target.id(), "rejected"));
            var reopened = await(reviews.reopen(source, target.id()));
            assertThat(List.of(reopened.status(), reopened.reversedMerge())).containsExactly("pending", false);
        } finally {
            if (sourceId != null) {
                await(longTerm.deleteEntity(sourceId));
            }
            await(longTerm.deleteEntity(neighbour.id()));
            await(longTerm.deleteEntity(target.id()));
        }
    }

    @Test
    void bulkAddsRelationshipsAndReportsAnEdgeToAnUnknownEntity() {
        var longTerm = client().longTerm();
        var alice = await(longTerm.addEntity(new NewEntity("TCK Bulk Rel " + UUID.randomUUID(), "person", null, null)));
        var acme = await(longTerm.addEntity(
                new NewEntity("TCK Bulk Employer " + UUID.randomUUID(), "organization", null, null)));
        try {
            assertThat(acme.id()).isNotEqualTo(alice.id());

            var result = await(longTerm.bulkAddRelationships(List.of(
                    new NewRelationship(alice.id(), acme.id(), "WORKS_AT", 0.7, null, null),
                    new NewRelationship(alice.id(), UUID.randomUUID(), "WORKS_AT", null, null, null))));

            assertThat(List.of(result.created(), result.reasserted(), result.failed()))
                    .containsExactly(1, 0, 1);
            var made = result.results().get(0);
            var refused = result.results().get(1);
            assertThat(List.of(made.index(), made.sourceId(), made.targetId(), made.created()))
                    .containsExactly(0, alice.id(), acme.id(), true);
            assertThat(made.getId()).isPresent();
            assertThat(List.of(refused.index(), refused.created())).containsExactly(1, false);
            assertThat(refused.getError()).isPresent();
            assertThat(await(longTerm.getEntity(alice.id(), null)).relationships())
                    .anySatisfy(relationship -> assertThat(List.of(relationship.id(), relationship.targetId()))
                            .containsExactly(made.id(), acme.id()));
        } finally {
            await(longTerm.deleteEntity(alice.id()));
            await(longTerm.deleteEntity(acme.id()));
        }
    }

    @Test
    void writesNothingForAnAddOrABulkAddWithAConfidenceOf0WhichTheServiceRefuses() {
        var longTerm = client().longTerm();
        var alice = await(longTerm.addEntity(new NewEntity("TCK Zero " + UUID.randomUUID(), "person", null, null)));
        var acme = await(longTerm.addEntity(
                new NewEntity("TCK Zero Employer " + UUID.randomUUID(), "organization", null, null)));
        try {
            assertThat(acme.id()).isNotEqualTo(alice.id());
            var refused = new NewRelationship(alice.id(), acme.id(), "WORKS_AT", 0.0, null, null);
            var batch = List.of(
                    new NewRelationship(alice.id(), acme.id(), "WORKS_AT", 0.7, null, null),
                    new NewRelationship(acme.id(), alice.id(), "EMPLOYS", 0.0, null, null));

            assertThatThrownBy(() -> longTerm.addRelationship(refused)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> longTerm.bulkAddRelationships(batch)).isInstanceOf(IllegalArgumentException.class);

            assertThat(await(longTerm.getEntity(alice.id(), null)).relationships())
                    .isEmpty();
        } finally {
            await(longTerm.deleteEntity(alice.id()));
            await(longTerm.deleteEntity(acme.id()));
        }
    }

    @Test
    void reportsAnEntityThatTheServiceMerged() {
        var longTerm = client().longTerm();
        var first = await(longTerm.addEntity(new NewEntity("TCK Merge " + UUID.randomUUID(), "concept", null, null)));
        try {
            var again = await(longTerm.addEntity(new NewEntity(first.name(), "concept", null, null)));

            assertThat(first.getResolution()).isEmpty();
            assertThat(again.getResolution())
                    .hasValueSatisfying(resolution -> assertThat(List.of(resolution.outcome(), resolution.mergedInto()))
                            .containsExactly("merged", first.id()));
            assertThat(List.of(again.id(), again.name())).containsExactly(first.id(), first.name());
        } finally {
            await(longTerm.deleteEntity(first.id()));
        }
    }

    @Test
    void startsATraceUnderAConversation() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));

        var trace = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: find a hotel in Zermatt"));

        assertThat(trace.id()).isNotNull();
        assertThat(List.of(trace.sessionId(), trace.task()))
                .containsExactly(conversation.id(), "TCK e2e: find a hotel in Zermatt");
        assertThat(trace.startedAt()).isNotNull();
        assertThat(trace.steps()).isEmpty();
        assertThat(trace.getOutcome()).isEmpty();
        assertThat(trace.getSuccess()).isEmpty();
        assertThat(trace.getCompletedAt()).isEmpty();

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void completesATraceWithItsOutcome() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var started = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: book a hotel in Zermatt"));

        var trace = await(client.reasoning()
                .completeTrace(started.id(), new TraceCompletion("Booked the Hotel Matterhorn", true)));

        assertThat(List.of(trace.id(), trace.sessionId(), trace.task()))
                .containsExactly(started.id(), conversation.id(), "TCK e2e: book a hotel in Zermatt");
        assertThat(trace.getOutcome()).contains("Booked the Hotel Matterhorn");
        assertThat(trace.getSuccess()).contains(true);
        assertThat(trace.getCompletedAt()).isPresent();

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void completesATraceWithoutAnOutcome() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var started = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: give up on a hotel"));

        var trace = await(client.reasoning().completeTrace(started.id()));

        assertThat(trace.id()).isEqualTo(started.id());
        assertThat(trace.getOutcome()).isEmpty();
        assertThat(trace.getSuccess()).isEmpty();
        assertThat(trace.getCompletedAt()).isPresent();

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void findsAStartedTraceByItsTask() throws InterruptedException {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var task = "TCK e2e: book a chalet in Zermatt "
                + UUID.randomUUID().toString().substring(0, 8);
        var started = await(client.reasoning().startTrace(conversation.id(), task));

        var found = similarTrace(client, task, started.id());

        assertThat(found).hasValueSatisfying(trace -> {
            assertThat(List.of(trace.sessionId(), trace.task())).containsExactly(conversation.id(), task);
            assertThat(trace.steps()).isEmpty();
            assertThat(trace.getSuccess()).isEmpty();
        });
        assertThat(await(client.reasoning().getSimilarTraces(task, 5, true, null)))
                .extracting(ReasoningTrace::id)
                .doesNotContain(started.id());

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void addsNumberedStepsToATrace() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var trace = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: find a hotel in Zermatt"));

        var first = await(client.reasoning()
                .addStep(trace.id(), new NewReasoningStep("Look up hotels", "search_hotels", "Found 3 hotels")));
        var second = await(client.reasoning()
                .addStep(trace.id(), new NewReasoningStep("Pick the cheapest", "compare_prices", null)));

        assertThat(first.id()).isNotNull();
        assertThat(List.of(first.traceId(), first.stepNumber(), first.thought(), first.action(), first.observation()))
                .containsExactly(trace.id(), 1, "Look up hotels", "search_hotels", "Found 3 hotels");
        assertThat(first.toolCalls()).isEmpty();
        assertThat(List.of(second.traceId(), second.stepNumber(), second.thought(), second.action()))
                .containsExactly(trace.id(), 2, "Pick the cheapest", "compare_prices");

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void startsATraceWithItsMetadataAndLinksTheMessageThatStartedIt() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var message = await(client.shortTerm().addMessage(conversation.id(), user("Find me a hotel")));

        var trace = await(client.reasoning()
                .startTrace(
                        conversation.id(),
                        new NewReasoningTrace(
                                "TCK e2e: find a hotel in Zermatt", Map.of("channel", "tck_e2e"), message.id())));
        var later = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: book the hotel"));

        assertThat(trace.metadata()).isEqualTo(Map.of("channel", "tck_e2e"));
        assertThatCode(() -> await(client.reasoning().linkTraceToMessage(later.id(), message.id())))
                .doesNotThrowAnyException();

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void recordsAStepWithItsMetadataUnderATrace() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var trace = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: find a hotel in Zermatt"));

        var step = await(client.reasoning()
                .recordStep(
                        conversation.id(),
                        new NewAgentStep(
                                "Look up hotels", "search_hotels", null, trace.id(), Map.of("model", "tck_e2e"))));

        assertThat(List.of(step.traceId(), step.stepNumber())).containsExactly(Optional.of(trace.id()), Optional.of(1));
        var read = await(client.reasoning().getTraceWithSteps(trace.id())).orElseThrow();
        assertThat(read.steps()).singleElement().satisfies(listed -> {
            assertThat(List.of(listed.id(), listed.stepNumber())).containsExactly(step.id(), 1);
            assertThat(listed.metadata()).isEqualTo(Map.of("model", "tck_e2e"));
        });

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void recordsAToolCallWithItsMessageAndTheEntitiesItTouched() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var message = await(client.shortTerm().addMessage(conversation.id(), user("Find me a hotel")));
        var hotel =
                await(client.longTerm().addEntity(new NewEntity("Hotel " + UUID.randomUUID(), "location", null, null)));
        try {
            var trace = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: find a hotel in Zermatt"));
            var step = await(client.reasoning()
                    .addStep(trace.id(), new NewReasoningStep("Look up hotels", "search_hotels", null)));

            await(client.reasoning()
                    .recordToolCall(
                            step.id(),
                            NewToolCall.builder("search_hotels", "{\"city\":\"Zermatt\"}")
                                    .status(ToolCallStatus.FAILURE)
                                    .error("upstream timed out")
                                    .messageId(message.id())
                                    .touchedEntityIds(List.of(hotel.id()))
                                    .build()));

            var read = await(client.reasoning().getTraceWithSteps(trace.id())).orElseThrow();
            assertThat(read.steps().get(0).toolCalls())
                    .singleElement()
                    .extracting(ToolCall::status, ToolCall::error)
                    .containsExactly(ToolCallStatus.FAILURE, "upstream timed out");
            assertThat(await(client.reasoning().explainStep(step.id())).influencedEntities())
                    .extracting(Entity::id)
                    .contains(hotel.id());
        } finally {
            await(client.longTerm().deleteEntity(hotel.id()));
            await(client.shortTerm().deleteConversation(conversation.id()));
        }
    }

    @Test
    void completesATraceWithItsErrorKindMetricsAndRelatedEntities() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var hotel =
                await(client.longTerm().addEntity(new NewEntity("Hotel " + UUID.randomUUID(), "location", null, null)));
        try {
            var trace = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: find a hotel in Zermatt"));
            var step = await(client.reasoning()
                    .addStep(trace.id(), new NewReasoningStep("Look up hotels", "search_hotels", null)));

            var completed = await(client.reasoning()
                    .completeTrace(
                            trace.id(),
                            new TraceCompletion(
                                    null,
                                    false,
                                    "no_results",
                                    Map.of("latency_ms", 820.5, "tokens", 1200.0),
                                    List.of(hotel.id()))));

            assertThat(completed.getSuccess()).contains(false);
            assertThat(completed.errorKind()).isEqualTo("no_results");
            assertThat(completed.metrics()).isEqualTo(Map.of("latency_ms", 820.5, "tokens", 1200.0));
            assertThat(await(client.reasoning().explainStep(step.id())).influencedEntities())
                    .extracting(Entity::id)
                    .contains(hotel.id());
        } finally {
            await(client.longTerm().deleteEntity(hotel.id()));
            await(client.shortTerm().deleteConversation(conversation.id()));
        }
    }

    @Test
    void findsTheTracesOfOneSessionAboveAScore() throws InterruptedException {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var other = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var task = "TCK e2e: book a chalet in Saas-Fee "
                + UUID.randomUUID().toString().substring(0, 8);
        var started = await(client.reasoning().startTrace(conversation.id(), task));
        await(client.reasoning().startTrace(other.id(), task));
        var search = new TraceSearch(task, 5, false, 0.01, conversation.id(), null);

        var deadline = Instant.now().plusSeconds(12);
        var traces = await(client.reasoning().getSimilarTraces(search));
        while (traces.stream().noneMatch(trace -> trace.id().equals(started.id()))
                && Instant.now().isBefore(deadline)) {
            Thread.sleep(1000);
            traces = await(client.reasoning().getSimilarTraces(search));
        }

        assertThat(traces).extracting(ReasoningTrace::id).contains(started.id());
        assertThat(traces).extracting(ReasoningTrace::sessionId).containsOnly(conversation.id());

        await(client.shortTerm().deleteConversation(conversation.id()));
        await(client.shortTerm().deleteConversation(other.id()));
    }

    @Test
    @Timeout(value = 90, unit = SECONDS)
    void findsAStepWithItsTracesTaskAndWithAUserOnlyThatUsersSteps() throws InterruptedException {
        var client = client();
        var userId = uniqueUserId();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(userId)));
        try {
            var tag = UUID.randomUUID().toString().substring(0, 8);
            var task = "TCK e2e: find a chalet " + tag;
            var trace = await(client.reasoning().startTrace(conversation.id(), task));
            var step = await(client.reasoning()
                    .addStep(trace.id(), new NewReasoningStep("Look up chalets " + tag, "search_chalets", null)));
            var query = "chalets " + tag;
            var search = new StepSearch(query, 50, null, 0.01, null);

            var deadline = Instant.now().plus(WORKER_WAIT);
            var found = stepMatch(client, search, step.id());
            while (found.isEmpty() && Instant.now().isBefore(deadline)) {
                Thread.sleep(1000);
                found = stepMatch(client, search, step.id());
            }

            assumeTrue(
                    found.isPresent(),
                    "the NAMS worker did not embed the step within " + WORKER_WAIT.toSeconds() + " s");
            assertThat(found).hasValueSatisfying(match -> {
                assertThat(match.getTask()).contains(task);
                assertThat(List.of(match.step().traceId(), match.step().thought()))
                        .containsExactly(trace.id(), "Look up chalets " + tag);
            });
            assertThat(stepMatch(client, new StepSearch(query, 50, null, 0.01, userId), step.id()))
                    .isPresent();
            assertThat(stepMatch(client, new StepSearch(query, 50, null, 0.01, uniqueUserId()), step.id()))
                    .isEmpty();
        } finally {
            await(client.shortTerm().deleteConversation(conversation.id()));
        }
    }

    private static Optional<StepMatch> stepMatch(MemoryClient client, StepSearch search, UUID stepId) {
        return await(client.reasoning().searchSteps(search)).stream()
                .filter(match -> match.step().id().equals(stepId))
                .findFirst();
    }

    @Test
    void mergesADuplicateAndNamesTheEntityThatRemains() {
        var longTerm = client().longTerm();
        var source = await(longTerm.addEntity(new NewEntity("DupA " + UUID.randomUUID(), "organization", null, null)));
        var target = await(longTerm.addEntity(new NewEntity("DupB " + UUID.randomUUID(), "organization", null, null)));
        try {
            assertThat(target.id())
                    .as("addEntity created a second entity, which NAMS entity resolution did not merge into the first")
                    .isNotEqualTo(source.id());
            var canonical = "Canonical " + UUID.randomUUID();

            var remaining = await(longTerm.mergeDuplicateEntities(source.id(), target.id(), canonical));

            assertThat(List.of(remaining.id(), remaining.name())).containsExactly(target.id(), canonical);
            assertThat(await(longTerm.getEntity(target.id(), null)).name()).isEqualTo(canonical);
        } finally {
            // When the precondition fails both ids name one entity, and a second delete would hide the failure.
            List.of(source.id(), target.id()).stream().distinct().forEach(id -> await(longTerm.deleteEntity(id)));
        }
    }

    @Test
    void readsAStartedTraceWithItsSteps() {
        var client = client();
        var userId = uniqueUserId();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(userId)));
        var started = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: find a hotel in Zermatt"));

        var trace = await(client.reasoning().getTraceWithSteps(started.id())).orElseThrow();

        assertThat(List.of(trace.id(), trace.sessionId(), trace.task()))
                .containsExactly(started.id(), conversation.id(), "TCK e2e: find a hotel in Zermatt");
        assertThat(trace.getUserId()).contains(userId);
        assertThat(trace.steps()).isEmpty();
        assertThat(trace.startedAt()).isNotNull();
        assertThat(trace.getUpdatedAt()).isPresent();
        assertThat(trace.getOutcome()).isEmpty();
        assertThat(trace.getCompletedAt()).isEmpty();

        await(client.deleteUserMemory(userId));
    }

    @Test
    void readsNoTraceForATraceThatDoesNotExist() {
        assertThat(await(client().reasoning().getTraceWithSteps(UUID.randomUUID())))
                .isEmpty();
    }

    @Test
    void pagesTracesWithTheirStepsAndToolCallsButNoToolOutput() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var first = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: find a hotel in Zermatt"));
        var step = await(
                client.reasoning().addStep(first.id(), new NewReasoningStep("Look up hotels", "search_hotels", null)));
        var call = await(client.reasoning()
                .recordToolCall(
                        step.id(),
                        NewToolCall.builder("search_hotels", "{\"city\":\"Zermatt\"}")
                                .output("{\"count\":3}")
                                .build()));
        var second = await(client.reasoning().startTrace(conversation.id(), "TCK e2e: book the hotel"));

        var page = await(client.reasoning().listTraces(new ListTraces(conversation.id(), 1, null, null)));
        var next = await(client.reasoning().listTraces(new ListTraces(conversation.id(), 1, 1, null)));

        assertThat(List.of(page.hasMore(), next.hasMore())).containsExactly(true, false);
        var traces =
                Stream.concat(page.traces().stream(), next.traces().stream()).toList();
        assertThat(traces).extracting(ReasoningTrace::id).containsExactlyInAnyOrder(first.id(), second.id());
        var listed = traces.stream()
                .filter(trace -> trace.id().equals(first.id()))
                .findFirst()
                .orElseThrow();
        assertThat(List.of(listed.sessionId(), listed.task()))
                .containsExactly(conversation.id(), "TCK e2e: find a hotel in Zermatt");
        assertThat(listed.steps()).singleElement().satisfies(listedStep -> {
            assertThat(List.of(listedStep.id(), listedStep.thought(), listedStep.action()))
                    .containsExactly(step.id(), "Look up hotels", "search_hotels");
            assertThat(listedStep.toolCalls()).singleElement().satisfies(tool -> {
                assertThat(List.of(tool.id(), tool.toolName(), tool.input()))
                        .containsExactly(call.id(), "search_hotels", "{\"city\":\"Zermatt\"}");
                assertThat(tool.getOutput()).isEmpty();
            });
        });

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void listsAConversationsAgentStepsAndRunsCypher() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(null)));
        var step = await(conversation.recordStep(new NewAgentStep("why", "act", "done")));

        assertThat(await(client.reasoning().listSteps(conversation.id()))).contains(step);
        assertThat(await(client.query().cypher("RETURN $n AS n", Map.of("n", 1)))
                        .columns())
                .containsExactly("n");

        var cypher = "UNWIND range(1, 1500) AS i RETURN i ORDER BY i";
        var first = await(client.query().cypher(cypher, Map.of()));
        assertThat(first.rows()).hasSize(1000);
        assertThat(first.hasMore()).isTrue();
        assertThat(first.getNextOffset()).contains(1000);
        var second = await(client.query().cypher(cypher, Map.of(), first.nextOffset()));
        assertThat(second.rows()).hasSize(500);
        assertThat(((Number) second.rows().get(0).get("i")).intValue()).isEqualTo(1001);
        assertThat(List.of(second.offset(), second.hasMore())).containsExactly(1000, false);
        assertThat(second.getNextOffset()).isEmpty();

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void refusesTheKeyOperationsToAWorkspaceKey() {
        var client = client();

        assertThatThrownBy(() -> await(client.auth().listApiKeys())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(
                        () -> await(client.auth().rotateApiKey(UUID.randomUUID().toString())))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void refusesAnUnknownRefreshToken() {
        assertThatThrownBy(() -> await(client().auth().refreshAccessToken("nams_obviously_not_a_refresh_token")))
                .isExactlyInstanceOf(AuthenticationException.class)
                .isInstanceOfSatisfying(
                        AuthenticationException.class,
                        failure -> assertThat(failure.statusCode()).isEqualTo(401));
    }

    private static final String ONTOLOGY_TEMPLATE = "conservation";
    private static final String ONTOLOGY_CLONE = ONTOLOGY_TEMPLATE + "-clone";

    /**
     * Revises a clone of a system template. The other workflows share the workspace, and a strict Ontology would
     * refuse their Entity writes, so no workflow here activates a version or migrates.
     */
    @Test
    void clonesRevisesDiffsAndDeletesAnOntology() {
        var client = client();
        var before = await(client.ontology().getActive());
        var summaries = await(client.ontology().list());
        assertThat(summaries).extracting(OntologySummary::name).contains(ONTOLOGY_TEMPLATE);
        // A run that was cancelled leaves its clone, and the service refuses a second one.
        for (var stale : summaries) {
            if (stale.name().equals(ONTOLOGY_CLONE) && !stale.system()) {
                await(client.ontology().delete(stale.id()));
            }
        }

        var first = await(client.ontology().cloneTemplate(ONTOLOGY_TEMPLATE));
        try {
            assertThat(first.revision()).isEqualTo(1);
            assertThat(first.getDocument())
                    .hasValueSatisfying(
                            document -> assertThat(document.entityTypes()).isNotEmpty());

            var detail = await(client.ontology().get(first.ontologyId()));
            assertThat(detail.record().name()).isEqualTo(ONTOLOGY_CLONE);
            assertThat(detail.versions()).extracting(OntologyVersion::id).contains(first.id());

            var second = await(client.ontology()
                    .update(
                            first.ontologyId(),
                            new NewOntologyRevision(first.document(), "strict", "e2e: strict validation")));
            assertThat(List.of(second.revision(), second.message())).containsExactly(2, "e2e: strict validation");
            assertThat(second.document()).isEqualTo(first.document());

            var revisionOne = await(client.ontology().getVersion(first.ontologyId(), 1));
            assertThat(List.of(revisionOne.id(), revisionOne.revision())).containsExactly(first.id(), 1);
            assertThat(revisionOne.document()).isEqualTo(first.document());

            var diff = await(client.ontology().diff(first.ontologyId(), 1, 2));
            assertThat(List.of(diff.fromRevision(), diff.toRevision())).containsExactly(1, 2);
            assertThat(diff.entityTypes().added()).isEmpty();
            assertThat(diff.entityTypes().removed()).isEmpty();

            assertThat(await(client.ontology().getActive())).isEqualTo(before);
        } finally {
            await(client.ontology().delete(first.ontologyId()));
        }

        assertThatThrownBy(() -> await(client.ontology().get(first.ontologyId())))
                .isInstanceOfSatisfying(
                        MemoryServiceException.class,
                        failure -> assertThat(failure.statusCode()).isEqualTo(404));
    }

    @Test
    void importsAnArrowsDocumentWithoutStoringIt() {
        var client = client();
        var count = await(client.ontology().list()).size();

        var draft = await(client.ontology()
                .importDocument(ImportDocument.ofContent(
                        "{\"nodes\":[{\"id\":\"n0\",\"labels\":[\"Hotel\"],\"properties\":{\"stars\":\"integer\"}},"
                                + "{\"id\":\"n1\",\"labels\":[\"City\"],\"properties\":{}}],"
                                + "\"relationships\":[{\"id\":\"r0\",\"type\":\"LOCATED_IN\",\"fromId\":\"n0\","
                                + "\"toId\":\"n1\",\"properties\":{}}]}",
                        "arrows")));

        assertThat(draft.detectedFormat()).isEqualTo("arrows");
        assertThat(draft.getDocument())
                .hasValueSatisfying(document -> assertThat(document.entityTypes())
                        .extracting(EntityTypeDef::label)
                        .contains("Hotel", "City"));
        assertThat(await(client.ontology().list())).hasSize(count);
    }

    /**
     * Activates an Ontology of its own, which would change what the other workflows write, so it runs only where
     * {@code RUN_ISOLATED_ONTOLOGY_TESTS} is 1: in the {@code java-ontology} job, whose workspace no other test
     * shares.
     */
    @Test
    @EnabledIfEnvironmentVariable(named = "RUN_ISOLATED_ONTOLOGY_TESTS", matches = "1")
    @Timeout(value = 90, unit = SECONDS)
    void listsAPendingTypeAndMapsItToADeclaredType() {
        var client = client();
        var before = await(client.ontology().getActive());
        assertThat(before.versionId()).as("the active version to bind back").isNotBlank();
        var name = "e2e-pending-" + UUID.randomUUID().toString().substring(0, 8);
        var first = await(client.ontology()
                .create(new NewOntologyRevision(
                        new OntologyDocument(
                                new DomainInfo(name, name),
                                List.of(new EntityTypeDef("Hotel", "LOCATION")),
                                List.of(),
                                Map.of()),
                        "permissive",
                        "e2e: pending types")));
        try {
            await(client.ontology().activate(first.id()));
            try {
                // A permissive Ontology takes an Entity of a type it does not declare, and queues the type.
                var entity =
                        await(client.longTerm().addEntity(new NewEntity("Alpine Lodge " + name, "Lodge", null, null)));
                try {
                    var lodges = await(client.ontology().listPendingTypes()).stream()
                            .filter(pending -> pending.label().equals("Lodge"))
                            .toList();
                    assertThat(lodges).hasSize(1);
                    var lodge = lodges.get(0);
                    assertThat(List.of(lodge.status(), lodge.count(), lodge.versionId(), lodge.firstSeenEntityId()))
                            .containsExactly(
                                    "pending", 1L, first.id(), entity.id().toString());
                    assertThat(await(client.ontology().listPendingTypes(first.ontologyId())))
                            .containsExactly(lodge);

                    var mapped = await(client.ontology().mapPendingType(first.ontologyId(), lodge.id(), "Hotel"));
                    assertThat(List.of(mapped.ontologyId(), mapped.revision(), mapped.validationMode()))
                            .containsExactly(first.ontologyId(), 2, "permissive");
                    assertThat(mapped.getDocument())
                            .hasValueSatisfying(document ->
                                    assertThat(document.extractionAliases()).isEqualTo(Map.of("Lodge", "Hotel")));
                    assertThat(await(client.ontology().listPendingTypes(first.ontologyId())))
                            .containsExactly(new PendingType(
                                    lodge.id(),
                                    lodge.label(),
                                    "mapped",
                                    lodge.count(),
                                    lodge.versionId(),
                                    lodge.firstSeenEntityId(),
                                    lodge.firstSeenAt()));
                    assertThat(await(client.ontology().getActive()).versionId()).isEqualTo(first.id());
                } finally {
                    await(client.longTerm().deleteEntity(entity.id()));
                }
            } finally {
                await(client.ontology().activate(before.versionId()));
            }
        } finally {
            await(client.ontology().delete(first.ontologyId()));
        }
    }

    @Test
    void storesADocumentAsANewOntology() {
        var client = client();
        var name = "e2e-created-" + UUID.randomUUID().toString().substring(0, 8);
        var active = await(client.ontology().getActive())
                .getDocument()
                .orElseThrow(() -> new AssertionError("the service sent no active ontology"));
        var schema = new OntologyDocument(
                new DomainInfo(name, name), active.entityTypes(), active.relationships(), active.extractionAliases());

        var version = await(client.ontology().create(new NewOntologyRevision(schema, null, "e2e")));
        try {
            assertThat(List.of(version.revision(), version.message())).containsExactly(1, "e2e");
            assertThat(version.getDocument())
                    .hasValueSatisfying(
                            document -> assertThat(document.domain()).isEqualTo(new DomainInfo(name, name)));
            assertThat(await(client.ontology().list()))
                    .extracting(OntologySummary::name)
                    .contains(name);
        } finally {
            await(client.ontology().delete(version.ontologyId()));
        }
    }

    @Test
    void readsTheSkillCapabilitiesTheSkillsThePublishedSkillsAndTheAudit() {
        var skills = client().skills();

        var capabilities = await(skills.getCapabilities());

        assertThat(capabilities).isNotNull();
        assertThat(await(skills.list())).isNotNull();
        assertThat(await(skills.listPublished()).skills()).isNotNull();
        assertThat(await(skills.getGovernance()).drifted()).isNotNull();
    }

    @Test
    void generatesASkillRunThatGetRunReadsOrIsRefusedWhenDistillationIsOff() {
        var client = client();
        var conversation = await(client.shortTerm().createConversation(new CreateConversation(uniqueUserId())));
        await(client.shortTerm()
                .addMessage(conversation.id(), user("Book the cheapest hotel in Zermatt for two nights.")));
        var scope = SkillScope.conversations(List.of(conversation.id()));

        if (await(client.skills().getCapabilities()).distillation()) {
            var runId = await(client.skills().generate(scope)).runId();
            assertThat(await(client.skills().getRun(runId)).id()).isEqualTo(runId);
        } else {
            assertThatThrownBy(() -> await(client.skills().generate(scope)))
                    .isInstanceOfSatisfying(MemoryServiceException.class, failure -> {
                        assertThat(failure.statusCode()).isEqualTo(501);
                        assertThat(failure.code()).contains("feature_disabled");
                    });
        }

        await(client.shortTerm().deleteConversation(conversation.id()));
    }

    @Test
    void answersNotFoundForEachCallOnASkillThatDoesNotExist() {
        var skills = client().skills();
        var skillId = "sk-e2e-missing-" + UUID.randomUUID();
        List<Supplier<CompletableFuture<?>>> calls = List.of(
                () -> skills.getRun("run-e2e-missing-" + UUID.randomUUID()),
                () -> skills.get(skillId),
                () -> skills.review(skillId, SkillReviewDecision.APPROVE),
                () -> skills.publish(skillId),
                () -> skills.delete(skillId),
                () -> skills.download(skillId),
                () -> skills.verify(skillId),
                () -> skills.getDrift(skillId));

        for (var call : calls) {
            assertThatThrownBy(() -> await(call.get()))
                    .isInstanceOfSatisfying(MemoryServiceException.class, failure -> {
                        assertThat(failure.statusCode()).isEqualTo(404);
                        assertThat(failure.code())
                                .hasValueSatisfying(code -> assertThat(code).contains("not found"));
                    });
        }
        assertThat(await(skills.explainProvenance(skillId)).skillId()).isEqualTo(skillId);
    }

    @Test
    void refusesAnEditOrAnExtractionOfASkillThatDoesNotExist() {
        var skills = client().skills();
        var skillId = "sk-e2e-missing-" + UUID.randomUUID();
        var ops = List.of(SkillEditOp.remove("step-001"));
        var capabilities = await(skills.getCapabilities());

        assertRefused(() -> skills.previewEdit(skillId, ops), 400);
        assertRefused(() -> skills.commitEdit(skillId, ops), capabilities.distillation() ? 404 : 501);
        assertRefused(
                () -> skills.extractSubprocedure(skillId, List.of("step-001")),
                capabilities.distillation() && capabilities.composition() ? 404 : 501);
    }

    private static void assertRefused(Supplier<CompletableFuture<?>> call, int status) {
        assertThatThrownBy(() -> await(call.get()))
                .isInstanceOfSatisfying(
                        MemoryServiceException.class,
                        failure -> assertThat(failure.statusCode()).isEqualTo(status));
    }

    /** The job's key is a Workspace API key: it reads its own workspace and settings, and no more. */
    @Test
    void listsOnlyTheWorkspaceOfTheKey() {
        var workspaces = await(client().workspace().list());

        assertThat(workspaces).singleElement().satisfies(workspace -> {
            assertThat(workspace.id()).isNotBlank();
            assertThat(workspace.name()).isNotBlank();
            assertThat(workspace.role()).isNotBlank();
        });
    }

    @Test
    void readsTheWorkspaceSettingsAndTheCallersInvitations() {
        var workspace = client().workspace();

        var resolution = await(workspace.getResolutionConfig());
        assertThat(resolution.enabled()).isNotNull();
        assertThat(resolution.autoMergeThreshold()).isNotNull();
        assertThat(resolution.corefMerge()).isNotNull();
        assertThat(resolution.vectorOverfetch()).isNotNull();
        var relations = await(workspace.getRelationsConfig());
        assertThat(relations.effectiveAllowedTypes()).isNotEmpty();
        Stream.of(relations.allowedTypes(), relations.ontologyTypes())
                .filter(Objects::nonNull)
                .forEach(types -> assertThat(relations.effectiveAllowedTypes()).containsAll(types));
        assertThat(await(workspace.listMyInvitations())).isNotNull();
    }

    /** The job's key is a Workspace API key, which lacks {@code workspace:admin}. */
    @Test
    void refusesAWorkspaceKeyWhatNeedsAUserTokenOrAnAdminKey() {
        var workspace = client().workspace();

        assertThatThrownBy(() -> await(workspace.get()))
                .isInstanceOfSatisfying(
                        ForbiddenException.class,
                        failure -> assertThat(failure.code()).contains("insufficient scope"));
        assertThatThrownBy(() -> await(workspace.listMembers())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> await(workspace.revealDatabaseCredentials())).isInstanceOf(ForbiddenException.class);
    }

    /** The job's key is a Workspace API key, so the service refuses it another workspace. */
    @Test
    void sendsTheWorkspaceToTheWorkspaceOperationsAndNotToTheKeyOperations() {
        var other = MemoryClient.create(MemoryClientConfiguration.builder()
                .workspaceId(UUID.randomUUID().toString())
                .build());

        assertThatThrownBy(() -> await(other.connect()))
                .isInstanceOfSatisfying(
                        ForbiddenException.class,
                        failure -> assertThat(failure.code()).contains("this key is bound to a different workspace"));
        assertThatThrownBy(() -> await(other.auth().listApiKeys()))
                .isInstanceOfSatisfying(
                        ForbiddenException.class,
                        failure -> assertThat(failure.code()).contains("user token or admin API key required"));
    }

    @Test
    void searchesTheEntitiesOfOneType() throws InterruptedException {
        var longTerm = client().longTerm();
        var concept =
                await(longTerm.addEntity(new NewEntity("TCKConcept-" + UUID.randomUUID(), "concept", null, null)));
        try {
            assumeTrue(
                    until(() -> ids(await(
                                    longTerm.searchEntities(new EntitySearch(concept.name(), "concept", 10, null))))
                            .contains(concept.id())),
                    "entity not yet indexed for search after 12s");

            var people = await(longTerm.searchEntities(new EntitySearch(concept.name(), "person", 10, null)));

            assertThat(ids(people)).doesNotContain(concept.id());
            assertThat(people).allSatisfy(e -> assertThat(e.type()).isEqualToIgnoringCase("person"));
        } finally {
            await(longTerm.deleteEntity(concept.id()));
        }
    }

    @Test
    void readsOnlyTheEntitiesOfOneUser() throws InterruptedException {
        var client = client();
        var longTerm = client.longTerm();
        var alice = uniqueUserId();
        var bob = uniqueUserId();
        try {
            var person = addUserEntity(client, "TCK N1 Person", "person", alice);
            var company = addUserEntity(client, "TCK N1 Acme", "organization", alice);
            assertThat(List.of(person.userId(), company.userId())).containsExactly(alice, alice);

            assertThat(until(() -> ids(await(longTerm.searchEntities(new EntitySearch(person.name(), null, 10, alice))))
                            .contains(person.id())))
                    .isTrue();
            assertThat(ids(await(longTerm.searchEntities(new EntitySearch(person.name(), null, 10, bob)))))
                    .doesNotContain(person.id());
            assertThat(ids(await(longTerm.listEntities(new ListEntities(null, null, alice)))
                            .entities()))
                    .containsExactlyInAnyOrder(person.id(), company.id());
            assertThat(await(longTerm.getEntityByName(new EntityLookup(person.name(), null, alice))))
                    .hasValueSatisfying(found -> assertThat(found.id()).isEqualTo(person.id()));
            assertThat(await(longTerm.getEntityByName(new EntityLookup(person.name(), null, bob))))
                    .isEmpty();
            assertThat(await(longTerm.getEntity(person.id(), alice)).userId()).isEqualTo(alice);
            assertThatThrownBy(() -> await(longTerm.getEntity(person.id(), bob)))
                    .isInstanceOfSatisfying(
                            MemoryServiceException.class,
                            failure -> assertThat(failure.statusCode()).isEqualTo(404));
            assertThat(await(longTerm.getEntityHistory(person.id(), alice)).entityId())
                    .isEqualTo(person.id());
            assertThat(await(longTerm.getEntityGraph(new GetEntityGraph(alice))).nodes())
                    .extracting(EntityGraphNode::id)
                    .containsExactlyInAnyOrder(person.id(), company.id());
            assertThat(List.of(await(longTerm.countEntities(alice)), await(longTerm.countEntities(bob))))
                    .containsExactly(2L, 0L);
        } finally {
            await(client.deleteUserMemory(alice));
        }
    }

    @Test
    void relatesTwoEntitiesOfOneUser() {
        var client = client();
        var alice = uniqueUserId();
        try {
            var person = addUserEntity(client, "TCK N1 Person", "person", alice);
            var company = addUserEntity(client, "TCK N1 Acme", "organization", alice);

            var relationship = await(client.longTerm()
                    .addRelationship(
                            new NewRelationship(person.id(), company.id(), "WORKS_AT", null, Map.of(), alice)));

            assertThat(List.of(relationship.sourceId(), relationship.targetId()))
                    .containsExactly(person.id(), company.id());
        } finally {
            await(client.deleteUserMemory(alice));
        }
    }

    @Test
    void readsOnlyTheConversationsOfOneUser() throws InterruptedException {
        var client = client();
        var alice = uniqueUserId();
        var bob = uniqueUserId();
        try {
            var conversation = await(client.shortTerm().createConversation(new CreateConversation(alice)));
            var text =
                    "TCK N1 chalet in Zermatt " + UUID.randomUUID().toString().substring(0, 8);
            var message = await(client.shortTerm().addMessage(conversation.id(), user(text)));
            var trace = await(client.reasoning().startTrace(conversation.id(), text));

            assertThat(until(() -> await(client.shortTerm()
                                    .searchMessages(new MessageSearch(text, conversation.id(), 10, null, alice)))
                            .stream()
                            .anyMatch(found -> found.id().equals(message.id()))))
                    .isTrue();
            assertThat(await(client.shortTerm().searchMessages(new MessageSearch(text, null, 10, null, bob))))
                    .extracting(Message::id)
                    .doesNotContain(message.id());
            assertThat(until(() -> await(client.reasoning().getSimilarTraces(text, 5, false, alice)).stream()
                            .anyMatch(found -> found.id().equals(trace.id())
                                    && found.getUserId().equals(Optional.of(alice)))))
                    .isTrue();
            assertThat(await(client.reasoning().getSimilarTraces(text, 5, false, bob)))
                    .extracting(ReasoningTrace::id)
                    .doesNotContain(trace.id());
            var alicesPage = await(client.reasoning().listTraces(new ListTraces(null, null, null, alice)));
            assertThat(alicesPage.traces()).extracting(ReasoningTrace::id).contains(trace.id());
            assertThat(alicesPage.traces())
                    .allSatisfy(found -> assertThat(found.getUserId()).contains(alice));
            assertThat(await(client.reasoning().listTraces(new ListTraces(null, null, null, bob)))
                            .traces())
                    .extracting(ReasoningTrace::id)
                    .doesNotContain(trace.id());
        } finally {
            await(client.deleteUserMemory(alice));
        }
    }

    @Test
    void deletesTheMemoryOfOneUser() {
        var client = client();
        var alice = uniqueUserId();
        addUserEntity(client, "TCK N1 Person", "person", alice);
        addUserEntity(client, "TCK N1 Acme", "organization", alice);
        await(client.shortTerm().createConversation(new CreateConversation(alice)));

        var deletion = await(client.deleteUserMemory(alice));

        assertThat(deletion.userId()).isEqualTo(alice);
        assertThat(deletion.deleted().entities()).isGreaterThanOrEqualTo(2);
        assertThat(deletion.deleted().conversations()).isGreaterThanOrEqualTo(1);
        assertThat(await(client.longTerm().listEntities(new ListEntities(null, null, alice)))
                        .entities())
                .isEmpty();
    }

    private static Entity addUserEntity(MemoryClient client, String name, String type, String userId) {
        return await(client.longTerm()
                .addEntity(
                        new NewEntity(name + " " + UUID.randomUUID().toString().substring(0, 8), type, null, userId)));
    }

    private static List<UUID> ids(List<Entity> entities) {
        return entities.stream().map(Entity::id).toList();
    }

    /** Asks the condition once a second until it holds or 12 seconds pass. */
    private static boolean until(java.util.function.BooleanSupplier condition) throws InterruptedException {
        var deadline = Instant.now().plusSeconds(12);
        while (true) {
            if (condition.getAsBoolean()) {
                return true;
            }
            if (Instant.now().isAfter(deadline)) {
                return false;
            }
            Thread.sleep(1000);
        }
    }

    private static MemoryClient client() {
        return MemoryClient.create();
    }

    private static String uniqueUserId() {
        return "tck-e2e-java-" + UUID.randomUUID();
    }

    /** The trace among those like the task, asked for once a second until it is found or 12 seconds pass. */
    private static Optional<ReasoningTrace> similarTrace(MemoryClient client, String task, UUID traceId)
            throws InterruptedException {
        var deadline = Instant.now().plusSeconds(12);
        while (true) {
            var found = await(client.reasoning().getSimilarTraces(task, 5, false, null)).stream()
                    .filter(trace -> trace.id().equals(traceId))
                    .findFirst();
            if (found.isPresent() || Instant.now().isAfter(deadline)) {
                return found;
            }
            Thread.sleep(1000);
        }
    }
}
