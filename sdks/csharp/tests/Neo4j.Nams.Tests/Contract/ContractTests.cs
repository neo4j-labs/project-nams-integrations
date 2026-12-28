using System.Reflection;
using System.Text.Json;
using System.Text.Json.Nodes;
using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Neo4j.Nams.Skills;
using Neo4j.Nams.Workspaces;
using Xunit;

namespace Neo4j.Nams.Tests.Contract;

/// <summary>
/// Runs a check that is expected to fail because of a gap that a later plan
/// item fixes. When the check passes, the gap is gone and the test fails, so
/// the item's PR must remove the marker.
/// </summary>
public static class Gap
{
    public static async Task Expect(string item, Func<Task> check)
    {
        try
        {
            await check();
        }
        catch (Exception)
        {
            return;
        }
        Assert.Fail($"passes, so the gap that {item} fixes is gone: remove the gap marker");
    }
}

/// <summary>
/// One contract test per method that <c>contract/coverage.json</c> maps for
/// C#: the method is called through the REST transport against a local stub,
/// the captured request must be the manifest's operation and match the pinned
/// spec, and the operation's fixture must match the spec and be mapped by the
/// SDK. A case with a gap is run through <see cref="Gap.Expect"/>.
/// </summary>
[Trait("Category", "Contract")]
public class ContractTests
{
    private static string Id(int n) => $"3f2b8c1e-5d4a-4e7b-9c6f-0000000000{n:00}";

    private static readonly string Conv = Id(1), Msg1 = Id(2), Msg2 = Id(3), Ent1 = Id(11), Ent2 = Id(12), Ent3 = Id(13), Step = Id(21),
        Tool = Id(22), Trace = Id(23), Tool2 = Id(24), Obs = Id(31), Refl = Id(32), Refl0 = Id(33), Key = Id(41), Rel = Id(61), Ws = Id(71),
        Ont = Id(51), Ver = Id(52), Job = Id(53), Ver0 = Id(54);
    private const string Lodge = "pt_5e0c2a91d4b7";
    private static readonly string Ws2 = Id(72), Inv = Id(91), Inv2 = Id(92), Ent4 = Id(14), Rel2 = Id(62);
    private static readonly string Ent15 = Id(15), Ent16 = Id(16), Rel3 = Id(63);
    private const string Alice = "auth0|65f1c2d4e5f6a7b8c9d0e1f1", Ivy = "auth0|65f1c2d4e5f6a7b8c9d0e1f2";
    private static readonly string Run = $"run-{Id(81)}", Skill = $"sk-run-{Id(81)}", SkillVersion = $"sv-run-{Id(81)}";
    /// <summary>The pairId that NAMS computes for the pair Ent4 → Ent1.</summary>
    private const string Pair = "f7c863dea2d47dfe";
    private const string T1 = "2026-08-26T09:15:30Z";
    private const string T2 = "2026-08-26T09:16:00Z";
    private const string Cursor = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI3VDEwOjAwOjAwWiJ9";
    private const string NextCursor = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI2VDA5OjE2OjAwWiJ9";
    /// <summary>The cursor of the entity page before the fixture's, and the one that NAMS computes for its last entity.</summary>
    private const string EntityCursor = "eyJ2IjoiQWRhIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTAifQ";
    private const string NextEntityCursor = "eyJ2IjoiQm9iIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTUifQ";

    /// <summary>User data that the SDK sends, and that NAMS returns, with its keys as written.</summary>
    private static Dictionary<string, string> SentMetadata() => new() { ["trip_id"] = "t-1" };
    private static readonly Dictionary<string, string?> SentStrings = new() { ["trip_id"] = "t-1" };
    private static readonly Dictionary<string, string> ReturnedMetadata = new() { ["sourceApp"] = "docs" };

    /// <summary>Relation types are user data: their keys go to NAMS and come back as written.</summary>
    private static Dictionary<string, string> RelationDescriptions() => new()
    {
        ["WORKS_AT"] = "Employment, current or past",
        ["located-in"] = "Kept as written",
    };

    private static readonly DatabaseConnectionInput External = new("neo4j+s://db.example.com", "nams", "external-password")
    {
        Database = "memory",
    };

    private static void MapsResolution(object? r, double review, bool corefMerge, int vectorOverfetch)
    {
        var c = (ResolutionConfig)r!;
        Assert.Equal((true, 0.92, review, 0.6, 0.4), (c.Enabled, c.AutoMergeThreshold, c.ReviewThreshold, c.EmbeddingWeight, c.FuzzyWeight));
        Assert.Equal((0.5, 0.55, 25, true), (c.FuzzyMinScore, c.SemanticMinScore, c.TopK, c.TypeStrict));
        Assert.Equal((corefMerge, vectorOverfetch), (c.CorefMerge, c.VectorOverfetch));
    }

    private sealed record Case(
        Func<MemoryClient, Task<object?>> Call,
        Action<object?>? Maps = null,
        Action<JsonNode?>? Sent = null,
        string? Gap = null,
        Dictionary<string, string>? Query = null,
        // The path of the first request, where the spec cannot tell its parameters apart.
        string? Path = null);

    private static void AssertJson(string expected, JsonNode? actual) =>
        Assert.True(JsonNode.DeepEquals(JsonNode.Parse(expected), actual), actual?.ToJsonString());

    private static Dictionary<string, string?>? Strings(Dictionary<string, object?>? map) =>
        map?.ToDictionary(kv => kv.Key, kv => kv.Value?.ToString());

    private static Dictionary<string, string?>? Strings(JsonNode? node) =>
        node?.AsObject().ToDictionary(kv => kv.Key, kv => kv.Value?.GetValue<string>());

    /// <summary>Reads a property that the SDK type may not have yet.</summary>
    private static object? Property(object target, string name)
    {
        var property = target.GetType().GetProperty(name, BindingFlags.Public | BindingFlags.Instance);
        Assert.True(property != null, $"{target.GetType().Name} has no property {name}");
        return property!.GetValue(target);
    }

    /// <summary>The travel ontology of the ontology fixtures.</summary>
    private static OntologyDocument Travel() => new()
    {
        Domain = new DomainInfo { Id = "travel", Name = "Travel", Description = "Trips and places", Tagline = "Go places", Emoji = "plane" },
        EntityTypes =
        {
            new EntityTypeDef
            {
                Label = "Hotel", PoleType = "LOCATION", Subtype = "Lodging", Description = "A place to stay",
                Color = "#1f77b4", Icon = "hotel", PiiSensitive = false,
                Properties =
                {
                    new PropertyDef
                    {
                        Name = "rating", Type = "string", Required = true, Unique = false,
                        Enum = new() { "budget", "standard", "luxury" }, Pii = false,
                        Default = JsonSerializer.SerializeToElement("standard"),
                    },
                },
            },
            new EntityTypeDef
            {
                Label = "Guest", PoleType = "PERSON", PiiSensitive = true,
                Properties = { new PropertyDef { Name = "email", Type = "string", Unique = true, Pii = true } },
            },
        },
        Relationships =
        {
            new RelationshipDef
            {
                Type = "STAYED_AT", Source = "Guest", Target = "Hotel", Description = "A guest's stay",
                Cardinality = "many_to_many", Properties = new() { new PropertyDef { Name = "since", Type = "date" } },
            },
        },
        ExtractionAliases = new() { ["inn"] = "Hotel", ["guesthouse"] = "Hotel" },
    };

    private static readonly JsonSerializerOptions WithoutNulls = new()
    {
        DefaultIgnoreCondition = System.Text.Json.Serialization.JsonIgnoreCondition.WhenWritingNull,
    };

    private static JsonNode FixtureJson(string operation) => JsonNode.Parse(Fixture.For(operation).Body!)!;

    private static JsonNode TravelWire() => FixtureJson("GET /v1/ontologies/active")["ontology"]!;

    /// <summary>A version as the SDK reads it: with the document that NAMS sends as JSON text in schema_json.</summary>
    private static JsonObject VersionRead(JsonNode wire)
    {
        var version = wire.DeepClone().AsObject();
        var text = version["schema_json"]!.GetValue<string>();
        version.Remove("schema_json");
        version["document"] = JsonNode.Parse(text);
        return version;
    }

    /// <summary>The result names each field as the pinned spec does, with its fixture value.</summary>
    private static void AssertReads(JsonNode expected, object? actual)
    {
        var read = JsonSerializer.SerializeToNode(actual, WithoutNulls);
        Assert.True(JsonNode.DeepEquals(expected, read), $"expected {expected.ToJsonString()}\n  got {read?.ToJsonString()}");
    }

    private static void AssertSends(JsonNode expected, JsonNode? body) =>
        Assert.True(JsonNode.DeepEquals(expected, body), $"expected {expected.ToJsonString()}\n  sent {body?.ToJsonString()}");

    private static readonly Dictionary<string, Case> Cases = new()
    {
        ["ClearAllDataAsync"] = new(
            async c => { await c.ClearAllDataAsync(); return null; }),
        ["DeleteUserMemoryAsync"] = new(
            async c => await c.DeleteUserMemoryAsync("alice"),
            r =>
            {
                var d = (UserMemoryDeletion)r!;
                Assert.Equal("alice", d.UserId);
                Assert.Equal(
                    (2, 7, 3, 1, 0, 1, 1, 1, 2, 1),
                    (d.Deleted.Conversations, d.Deleted.Messages, d.Deleted.Entities, d.Deleted.Relationships, d.Deleted.Aliases,
                        d.Deleted.Observations, d.Deleted.Reflections, d.Deleted.ReasoningTraces, d.Deleted.AgentSteps, d.Deleted.ToolCalls));
            },
            Query: new() { ["userId"] = "alice" }),

        // Short-term memory
        ["ShortTerm.AddMessageAsync"] = new(
            async c => await c.ShortTerm.AddMessageAsync(Conv, MessageRole.User, "Find hotels in Zermatt", SentMetadata()),
            r =>
            {
                var m = (Message)r!;
                Assert.Equal((Msg1, "user", Conv), (m.Id, m.Role, m.ConversationId));
                Assert.Equal(ReturnedMetadata, m.Metadata);
            },
            body => Assert.Equal(SentStrings, Strings(body!["metadata"]))),
        ["ShortTerm.GetConversationAsync"] = new(
            async c => await c.ShortTerm.GetConversationAsync(Conv),
            r =>
            {
                var conv = (Conversation)r!;
                Assert.Equal(new[] { Msg1, Msg2 }, conv.Messages.Select(m => m.Id));
                Assert.Equal(T1, conv.Messages[0].Timestamp);
                Assert.Equal(ReturnedMetadata, conv.Messages[0].Metadata);
            }),
        ["ShortTerm.SearchMessagesAsync (POST /v1/conversations/{id}/search)"] = new(
            async c => await c.ShortTerm.SearchMessagesAsync("hotels", Conv, 5, threshold: 0.5),
            r =>
            {
                var m = ((List<Message>)r!)[0];
                Assert.Equal(Msg1, m.Id);
                Assert.Equal(ReturnedMetadata, m.Metadata);
            }),
        ["ShortTerm.SearchMessagesAsync (POST /v1/messages/search)"] = new(
            async c => await c.ShortTerm.SearchMessagesAsync("hotels", limit: 5, threshold: 0.5, userId: "alice"),
            r =>
            {
                var m = ((List<Message>)r!)[0];
                Assert.Equal((Msg1, Conv), (m.Id, m.ConversationId));
                Assert.Equal(ReturnedMetadata, m.Metadata);
            },
            body => Assert.Equal("""{"query":"hotels","limit":5,"userId":"alice"}""", body!.ToJsonString())),
        ["ShortTerm.CreateConversationAsync"] = new(
            async c => await c.ShortTerm.CreateConversationAsync("alice", SentMetadata()),
            r =>
            {
                var conv = (Conversation)r!;
                Assert.Equal((Conv, "alice", Ws), (conv.Id, conv.UserId, conv.WorkspaceId));
                Assert.Equal(ReturnedMetadata, conv.Metadata);
            },
            body => Assert.Equal(SentStrings, Strings(body!["metadata"]))),
        ["ShortTerm.ListConversationsAsync"] = new(
            async c => await c.ShortTerm.ListConversationsAsync(1, Cursor, userId: "alice"),
            r =>
            {
                var page = (ConversationPage)r!;
                var conv = page.Conversations[0];
                Assert.Equal((Conv, "alice", "Trip to Zermatt"), (conv.Id, conv.UserId, conv.Title));
                Assert.Equal(ReturnedMetadata, conv.Metadata);
                Assert.Equal(NextCursor, page.NextCursor);
            },
            Query: new() { ["limit"] = "1", ["cursor"] = Cursor, ["userId"] = "alice" }),
        ["ShortTerm.GetConversationMetadataAsync"] = new(
            async c => await c.ShortTerm.GetConversationMetadataAsync(Conv),
            r =>
            {
                var conv = (Conversation)r!;
                Assert.Equal((Conv, "alice", Ws, T1), (conv.Id, conv.UserId, conv.WorkspaceId, conv.CreatedAt));
                Assert.Equal(ReturnedMetadata, conv.Metadata);
            }),
        ["ShortTerm.DeleteConversationAsync"] = new(
            async c => await c.ShortTerm.DeleteConversationAsync(Conv, ConversationPurge.Extracted),
            r =>
            {
                var purged = ((DeleteConversationResult)r!).Purged!;
                Assert.Equal((4, 6, 2), (purged.Entities, purged.Relationships, purged.Aliases));
            },
            Query: new() { ["purge"] = "extracted" }),
        ["ShortTerm.GetExtractionStatusAsync"] = new(
            async c => await c.ShortTerm.GetExtractionStatusAsync(Conv),
            r =>
            {
                var status = (ExtractionStatus)r!;
                Assert.Equal(2, status.Messages.Count);
                var (done, failed) = (status.Messages[0], status.Messages[1]);
                Assert.Equal((Msg1, "user", ExtractionState.Done, "2026-08-26T09:15:42.517Z", 1, (string?)null),
                    (done.Id, done.Role, done.Status, done.LastRunAt, done.Attempts, done.Error));
                Assert.Equal((Msg2, "assistant", ExtractionState.Error, "2026-08-26T09:16:05.031Z", 2, "extraction timed out"),
                    (failed.Id, failed.Role, failed.Status, failed.LastRunAt, failed.Attempts, failed.Error));
                Assert.Equal(new Dictionary<string, int> { ["done"] = 1, ["error"] = 1 }, status.Summary);
            }),
        ["ShortTerm.GetContextAsync"] = new(
            async c => await c.ShortTerm.GetContextAsync(Conv),
            r =>
            {
                var ctx = (ConversationContext)r!;
                Assert.Equal(Msg2, ctx.RecentMessages[0].Id);
                Assert.Equal(Refl, ctx.Reflections[0].Id);
                Assert.Equal(new List<string> { Obs }, Property(ctx.Reflections[0], "SourceObsIds"));
                Assert.Equal(new List<string> { Msg1, Msg2 }, Property(ctx.Observations[0], "SourceMsgIds"));
            }),
        ["ShortTerm.BulkAddMessagesAsync"] = new(
            async c => await c.ShortTerm.BulkAddMessagesAsync(Conv, new[]
            {
                new BulkMessageInput { Role = "user", Content = "Find hotels in Zermatt", Metadata = SentMetadata() },
                new BulkMessageInput { Role = "assistant", Content = "Here are three hotels." },
            }),
            r =>
            {
                var messages = (List<Message>)r!;
                Assert.Equal(new[] { Msg1, Msg2 }, messages.Select(m => m.Id));
                Assert.Equal(ReturnedMetadata, messages[0].Metadata);
            },
            body => Assert.Equal(SentStrings, Strings(body!["messages"]![0]!["metadata"]))),
        ["ShortTerm.GetObservationsAsync"] = new(
            async c => await c.ShortTerm.GetObservationsAsync(Conv, 10),
            r =>
            {
                var o = ((List<Observation>)r!)[0];
                Assert.Equal((Obs, Conv), (o.Id, o.ConversationId));
                Assert.Equal(new List<string> { Msg1, Msg2 }, Property(o, "SourceMsgIds"));
            }),
        ["ShortTerm.GetReflectionsAsync"] = new(
            async c => await c.ShortTerm.GetReflectionsAsync(Conv),
            r =>
            {
                var refl = ((List<Reflection>)r!)[0];
                Assert.Equal((Refl, Conv), (refl.Id, refl.ConversationId));
                Assert.Equal(new List<string> { Obs }, Property(refl, "SourceObsIds"));
                Assert.Equal(Refl0, Property(refl, "SupersededById"));
            }),

        // Long-term memory
        ["LongTerm.AddEntityAsync"] = new(
            async c => await c.LongTerm.AddEntityAsync("Alice", "PERSON", "A traveller",
                new Dictionary<string, string> { ["home_town"] = "Bern" }, userId: "alice"),
            r =>
            {
                var e = (Entity)r!;
                Assert.Equal((Ent1, "Alice", "PERSON", "A traveller", "alice"), (e.Id, e.Name, e.Type, e.Description, e.UserId));
                Assert.Null(e.Resolution);
            },
            body => AssertJson(
                """{"name":"Alice","type":"PERSON","description":"A traveller","properties":{"home_town":"Bern"},"userId":"alice"}""",
                body)),
        ["LongTerm.BulkAddEntitiesAsync"] = new(
            async c => await c.LongTerm.BulkAddEntitiesAsync(
            [
                new NewEntity
                {
                    Name = "Alice", Type = "PERSON", Description = "A traveller",
                    Properties = new Dictionary<string, string> { ["home_town"] = "Bern" }, UserId = "alice",
                },
                new NewEntity { Name = "Alice Smith", Type = "PERSON", UserId = "alice" },
                new NewEntity { Name = "Zermat", Type = "LOCATION" },
                new NewEntity { Name = "Matterhorn", Type = "Peak" },
            ]),
            r => Assert.Equivalent(new BulkEntitiesResult
            {
                Created = 1, Merged = 1, ReviewPending = 1, Failed = 1,
                Results =
                [
                    new BulkEntityOutcome { Index = 0, Name = "Alice", Type = "PERSON", Id = Ent1, Resolution = "created", UserId = "alice" },
                    new BulkEntityOutcome
                    {
                        Index = 1, Name = "Alice Smith", Type = "PERSON", Id = Ent1, Resolution = "merged", MergedInto = Ent1, UserId = "alice",
                    },
                    new BulkEntityOutcome { Index = 2, Name = "Zermat", Type = "LOCATION", Id = Ent3, Resolution = "review_pending", DuplicateOf = Ent2 },
                    new BulkEntityOutcome
                    {
                        Index = 3, Name = "Matterhorn", Type = "Peak", Error = "Type \"Peak\" is not declared in the active ontology (revision 2)",
                    },
                ],
            }, r, strict: true),
            body => AssertJson(
                """
                {"entities":[
                  {"name":"Alice","type":"PERSON","description":"A traveller","properties":{"home_town":"Bern"},"userId":"alice"},
                  {"name":"Alice Smith","type":"PERSON","userId":"alice"},
                  {"name":"Zermat","type":"LOCATION"},
                  {"name":"Matterhorn","type":"Peak"}
                ]}
                """,
                body)),
        ["LongTerm.SearchEntitiesAsync"] = new(
            async c => await c.LongTerm.SearchEntitiesAsync("Alice", 5, type: "PERSON", userId: "alice"),
            r =>
            {
                var e = ((List<Entity>)r!)[0];
                Assert.Equal((Ent1, "Alice", "PERSON", 0.9, "alice"), (e.Id, e.Name, e.Type, e.Confidence, e.UserId));
            },
            body => Assert.Equal("""{"query":"Alice","limit":5,"type":"PERSON","userId":"alice"}""", body!.ToJsonString())),
        ["LongTerm.GetEntityByNameAsync"] = new(
            async c => await c.LongTerm.GetEntityByNameAsync("Alice", type: "PERSON", userId: "alice"),
            r =>
            {
                var e = (Entity)r!;
                Assert.Equal((Ent1, "Alice", "PERSON", "extraction"), (e.Id, e.Name, e.Type, e.SourceStage));
            },
            Query: new() { ["name"] = "Alice", ["type"] = "PERSON", ["userId"] = "alice" }),
        ["LongTerm.ListEntitiesAsync"] = new(
            async c => await c.LongTerm.ListEntitiesAsync("PERSON", 2, sort: EntitySort.Name, order: SortOrder.Asc,
                cursor: EntityCursor, from: new DateTimeOffset(2026, 8, 1, 0, 0, 0, TimeSpan.Zero),
                to: new DateTimeOffset(2026, 9, 1, 1, 59, 59, 500, TimeSpan.FromHours(2))),
            r =>
            {
                var page = (EntityPage)r!;
                var e = page.Entities[0];
                Assert.Equal((Ent1, "Alice", T1, "extraction", "alice"), (e.Id, e.Name, e.CreatedAt, e.SourceStage, e.UserId));
                Assert.Equivalent(new Entity
                {
                    Id = Ent15, Name = "Bob", Type = "PERSON", Description = "",
                    CreatedAt = "2026-08-27T10:00:00Z", UpdatedAt = "2026-08-27T10:00:00Z",
                }, page.Entities[1], strict: true);
                Assert.Equal(NextEntityCursor, page.NextCursor);
            },
            Query: new()
            {
                ["type"] = "PERSON", ["limit"] = "2", ["sort"] = "name", ["order"] = "asc", ["cursor"] = EntityCursor,
                ["from"] = "2026-08-01T00:00:00Z", ["to"] = "2026-08-31T23:59:59.5Z",
            }),
        ["LongTerm.GetRelatedEntitiesAsync"] = new(
            async c => await c.LongTerm.GetRelatedEntitiesAsync(Ent1, relationshipType: "knows", depth: 3, limit: 2, userId: "alice"),
            r => Assert.Equivalent(new RelatedEntityList
            {
                Entities =
                [
                    new RelatedEntity
                    {
                        Id = Ent2, Name = "Zermatt", Type = "LOCATION", Description = "A village below the Matterhorn",
                        CreatedAt = T1, UpdatedAt = T2, Confidence = 0.8, SourceStage = "extraction", UserId = "alice", Hops = 1,
                    },
                    new RelatedEntity
                    {
                        Id = Ent3, Name = "Gornergrat", Type = "LOCATION", Description = "", CreatedAt = T2, UserId = "alice", Hops = 2,
                    },
                ],
                Truncated = true,
            }, r, strict: true),
            Query: new() { ["depth"] = "3", ["relationshipType"] = "knows", ["limit"] = "2", ["userId"] = "alice" }),
        ["LongTerm.GetEntityAsync"] = new(
            async c => await c.LongTerm.GetEntityAsync(Ent1, userId: "alice"),
            r =>
            {
                var e = (Entity)r!;
                Assert.Equal((Ent1, "Alice"), (e.Id, e.Name));
                var rel = e.Relationships![0];
                Assert.Equal((Rel, "VISITED", Ent2, "Zermatt"), (rel.Id, rel.Type, rel.TargetId, rel.TargetName));
                Assert.Equal("out", Property(rel, "Direction"));
            },
            Query: new() { ["userId"] = "alice" }),
        ["LongTerm.UpdateEntityAsync"] = new(
            async c => await c.LongTerm.UpdateEntityAsync(Ent1, "Alice Smith", "A frequent traveller"),
            r =>
            {
                var e = (Entity)r!;
                Assert.Equal((Ent1, "Alice Smith", "A frequent traveller"), (e.Id, e.Name, e.Description));
            },
            body => Assert.Equal(new Dictionary<string, string?> { ["name"] = "Alice Smith", ["description"] = "A frequent traveller" }, Strings(body))),
        ["LongTerm.DeleteEntityAsync"] = new(
            async c => { await c.LongTerm.DeleteEntityAsync(Ent1); return null; }),
        ["LongTerm.SetEntityFeedbackAsync"] = new(
            async c => await c.LongTerm.SetEntityFeedbackAsync(Ent1, 0.9, true),
            r =>
            {
                var f = (EntityFeedbackResult)r!;
                Assert.Equal((Ent1, true), (f.Id, f.Updated));
            }),
        ["LongTerm.GetEntityHistoryAsync"] = new(
            async c => await c.LongTerm.GetEntityHistoryAsync(Ent1, userId: "alice"),
            r =>
            {
                var h = (EntityHistory)r!;
                Assert.Equal(Ent1, h.EntityId);
                var m = h.Mentions[0];
                Assert.Equal((Conv, Msg1, T1), (m.ConversationId, m.MessageId, m.Timestamp));
            },
            Query: new() { ["userId"] = "alice" }),
        ["LongTerm.MergeEntitiesAsync"] = new(
            async c => await c.LongTerm.MergeEntitiesAsync(Ent2, Ent1),
            r =>
            {
                var m = (EntityMergeResult)r!;
                Assert.Equal((Ent2, Ent1, "merged"), (m.SourceId, m.TargetId, m.Status));
            }),
        ["LongTerm.GetEntityGraphAsync"] = new(
            async c => await c.LongTerm.GetEntityGraphAsync(2, "alice", type: "PERSON",
                from: new DateTimeOffset(2026, 8, 1, 0, 0, 0, TimeSpan.Zero),
                to: new DateTimeOffset(2026, 8, 31, 23, 59, 59, TimeSpan.Zero)),
            r => Assert.Equivalent(new EntityGraph
            {
                Nodes =
                [
                    new EntityGraphNode { Id = Ent16, Name = "Carol", Type = "PERSON" },
                    new EntityGraphNode { Id = Ent1, Name = "Alice", Type = "PERSON" },
                ],
                Edges = [new EntityGraphEdge { Id = Rel3, Source = Ent1, Target = Ent16, Type = "KNOWS" }],
                Truncated = true,
            }, r, strict: true),
            Query: new()
            {
                ["limit"] = "2", ["userId"] = "alice", ["type"] = "PERSON",
                ["from"] = "2026-08-01T00:00:00Z", ["to"] = "2026-08-31T23:59:59Z",
            }),
        ["LongTerm.CountEntitiesAsync"] = new(
            async c => await c.LongTerm.CountEntitiesAsync(userId: "alice"),
            r => Assert.Equal(3L, (long)r!),
            Query: new() { ["userId"] = "alice" }),
        ["LongTerm.AddRelationshipAsync"] = new(
            async c => await c.LongTerm.AddRelationshipAsync(Ent1, Ent2, "VISITED", new() { ["trip_id"] = "t-1" },
                confidence: 0.8, userId: "alice"),
            r =>
            {
                var rel = (Relationship)r!;
                Assert.Equal((Rel, Ent1, Ent2, "VISITED"), (rel.Id, rel.SourceId, rel.TargetId, rel.RelationshipType));
                Assert.Equal(("visited", 0.8, true), (rel.Predicate, rel.Confidence, rel.Created));
            },
            body =>
            {
                Assert.Equal(SentStrings, Strings(body!["properties"]));
                Assert.Equal(
                    new[] { "confidence", "properties", "relationshipType", "sourceId", "targetId", "userId" },
                    body.AsObject().Select(kv => kv.Key).Order());
                Assert.Equal(0.8, body["confidence"]!.GetValue<double>());
                Assert.Equal("alice", body["userId"]!.GetValue<string>());
            }),
        ["LongTerm.BulkAddRelationshipsAsync"] = new(
            async c => await c.LongTerm.BulkAddRelationshipsAsync(
            [
                new NewRelationship
                {
                    SourceId = Ent1, TargetId = Ent2, RelationshipType = "VISITED", Confidence = 0.8,
                    Properties = new Dictionary<string, object?> { ["trip_id"] = "t-1" }, UserId = "alice",
                },
                new NewRelationship { SourceId = Ent1, TargetId = Ent3, RelationshipType = "admires" },
                new NewRelationship { SourceId = Ent2, TargetId = Ent4, RelationshipType = "NEAR" },
            ]),
            r => Assert.Equivalent(new BulkRelationshipsResult
            {
                Created = 1, Reasserted = 1, Failed = 1,
                Results =
                [
                    new BulkRelationshipOutcome
                    {
                        Index = 0, Id = Rel, SourceId = Ent1, TargetId = Ent2, RelationshipType = "VISITED",
                        Predicate = "visited", Confidence = 0.8, Created = true,
                    },
                    new BulkRelationshipOutcome
                    {
                        Index = 1, Id = Rel2, SourceId = Ent1, TargetId = Ent3, RelationshipType = "RELATED_TO",
                        Predicate = "admires", Confidence = 0.9,
                    },
                    new BulkRelationshipOutcome
                    {
                        Index = 2, SourceId = Ent2, TargetId = Ent4, Error = "source or target entity not found in this workspace",
                    },
                ],
            }, r, strict: true),
            body => AssertJson(
                $$"""
                {"relationships":[
                  {"sourceId":"{{Ent1}}","targetId":"{{Ent2}}","relationshipType":"VISITED","confidence":0.8,"properties":{"trip_id":"t-1"},"userId":"alice"},
                  {"sourceId":"{{Ent1}}","targetId":"{{Ent3}}","relationshipType":"admires"},
                  {"sourceId":"{{Ent2}}","targetId":"{{Ent4}}","relationshipType":"NEAR"}
                ]}
                """,
                body)),
        ["LongTerm.ExpandGraphAsync"] = new(
            async c => await c.LongTerm.ExpandGraphAsync(Ent1, [Ent3], depth: 2, userId: "alice"),
            r =>
            {
                var g = (ExpandedGraph)r!;
                Assert.Equal((true, 5, 2), (g.Truncated, g.Total, g.Shown));
                Assert.Equal([(Ent2, "Entity,LOCATION"), (Msg1, "Message")], g.Nodes.Select(n => (n.Id, string.Join(",", n.Labels))));
                AssertJson(
                    $$"""{"id":"{{Ent2}}","name":"Zermatt","type":"LOCATION","aliases":["Zermatt VS"],"mention_count":3}""",
                    JsonSerializer.SerializeToNode(g.Nodes[0].Properties));
                AssertJson(
                    $$"""{"id":"{{Msg1}}","role":"user","content":"Alice is planning a trip to Zermatt."}""",
                    JsonSerializer.SerializeToNode(g.Nodes[1].Properties));
                Assert.Equivalent(new List<ExpandedEdge>
                {
                    new()
                    {
                        Id = $"{Ent1}|VISITED|{Ent2}", SourceId = Ent1, TargetId = Ent2, Type = "VISITED", LegacyType = "",
                        Confidence = 0.8, Method = "api", Predicate = "visited", SourceMessageCount = 0,
                    },
                    new()
                    {
                        Id = $"{Msg1}|MENTIONS|{Ent1}", SourceId = Msg1, TargetId = Ent1, Type = "MENTIONS", LegacyType = "",
                        Confidence = 0.95, Method = "llm", Predicate = "", SourceMessageCount = 1,
                    },
                }, g.Edges, strict: true);
            },
            body => AssertJson($$"""{"nodeId":"{{Ent1}}","loadedIds":["{{Ent3}}"],"depth":2,"userId":"alice"}""", body)),

        // Reasoning memory
        ["Reasoning.StartTraceAsync"] = new(
            async c => await c.Reasoning.StartTraceAsync(Conv, "Find a hotel in Zermatt",
                metadata: SentMetadata(), triggeredByMessageId: Msg1),
            r =>
            {
                var t = (ReasoningTrace)r!;
                Assert.Equal((Trace, Conv, "Find a hotel in Zermatt", T1), (t.Id, t.SessionId, t.Task, t.StartedAt));
                Assert.Empty(t.Steps);
                Assert.Equal((null, null, null), (t.Outcome, t.Success, t.CompletedAt));
            },
            body => Assert.True(JsonNode.DeepEquals(
                new JsonObject
                {
                    ["conversationId"] = Conv,
                    ["task"] = "Find a hotel in Zermatt",
                    ["metadata"] = new JsonObject { ["trip_id"] = "t-1" },
                    ["triggeredByMessageId"] = Msg1,
                },
                body), body!.ToJsonString())),
        ["Reasoning.CompleteTraceAsync"] = new(
            async c => await c.Reasoning.CompleteTraceAsync(Trace, "Booked the Hotel Matterhorn", true,
                errorKind: "none", metrics: new() { ["latency_ms"] = 820.5, ["tokens"] = 1200 }, relatedEntityIds: [Ent2]),
            r =>
            {
                var t = (ReasoningTrace)r!;
                Assert.Equal((Trace, Conv, "Find a hotel in Zermatt", T1), (t.Id, t.SessionId, t.Task, t.StartedAt));
                Assert.Empty(t.Steps);
                Assert.Equal(("Booked the Hotel Matterhorn", true, T2), (t.Outcome, t.Success, t.CompletedAt));
            },
            body => Assert.True(JsonNode.DeepEquals(
                new JsonObject
                {
                    ["outcome"] = "Booked the Hotel Matterhorn",
                    ["success"] = true,
                    ["errorKind"] = "none",
                    ["metrics"] = new JsonObject { ["latency_ms"] = 820.5, ["tokens"] = 1200.0 },
                    ["relatedEntityIds"] = new JsonArray(Ent2),
                },
                body), body!.ToJsonString())),
        ["Reasoning.GetTraceWithStepsAsync"] = new(
            async c => await c.Reasoning.GetTraceWithStepsAsync(Trace),
            r => Assert.Equivalent(new ReasoningTrace
            {
                Id = Trace,
                SessionId = Conv,
                UserId = "alice",
                Task = "Find a hotel in Zermatt",
                Outcome = "No hotel had a free room",
                Success = false,
                ErrorKind = "no_results",
                Metrics = new() { ["latencyMs"] = 820.5, ["tokens"] = 1200 },
                Metadata = new() { ["channel"] = "web" },
                StartedAt = T1,
                CompletedAt = "2026-08-26T09:16:10Z",
                UpdatedAt = "2026-08-26T09:16:10Z",
                Steps =
                {
                    new ReasoningStep
                    {
                        Id = Step,
                        TraceId = Trace,
                        SessionId = Conv,
                        StepNumber = 1,
                        Thought = "Look up hotels",
                        Action = "search_hotels",
                        Observation = "No hotel has a free room",
                        Metadata = new() { ["model"] = "gpt-4o" },
                        CreatedAt = T1,
                        ToolCalls =
                        {
                            new ToolCall
                            {
                                Id = Tool,
                                ToolName = "search_hotels",
                                Input = "{\"city\":\"Zermatt\"}",
                                Status = ToolCallStatus.Timeout,
                                DurationMs = 5000,
                                Error = "upstream timed out",
                                CreatedAt = "2026-08-26T09:15:31Z",
                            },
                            new ToolCall
                            {
                                Id = Tool2,
                                ToolName = "search_hotels",
                                Input = "{\"city\":\"Zermatt\"}",
                                Output = "{\"hotels\":[]}",
                                Status = ToolCallStatus.Success,
                                DurationMs = 120,
                                CreatedAt = "2026-08-26T09:15:37Z",
                            },
                        },
                    },
                },
            }, (ReasoningTrace)r!, strict: true)),
        ["Reasoning.ListTracesAsync"] = new(
            async c => await c.Reasoning.ListTracesAsync(Conv, limit: 1, offset: 2, userId: "alice"),
            r => Assert.Equivalent(new TracePage
            {
                Traces =
                {
                    new ReasoningTrace
                    {
                        Id = Trace,
                        SessionId = Conv,
                        UserId = "alice",
                        Task = "Find a hotel in Zermatt",
                        Outcome = "No hotel had a free room",
                        Success = false,
                        ErrorKind = "no_results",
                        Metrics = new() { ["latencyMs"] = 820.5, ["tokens"] = 1200 },
                        Metadata = new() { ["channel"] = "web" },
                        StartedAt = T1,
                        CompletedAt = "2026-08-26T09:16:10Z",
                        UpdatedAt = "2026-08-26T09:16:10Z",
                        Steps =
                        {
                            new ReasoningStep
                            {
                                Id = Step,
                                TraceId = Trace,
                                SessionId = Conv,
                                StepNumber = 1,
                                Thought = "Look up hotels",
                                Action = "search_hotels",
                                Observation = "No hotel has a free room",
                                Metadata = new() { ["model"] = "gpt-4o" },
                                CreatedAt = T1,
                                ToolCalls =
                                {
                                    new ToolCall
                                    {
                                        Id = Tool,
                                        ToolName = "search_hotels",
                                        Input = "{\"city\":\"Zermatt\"}",
                                        Status = ToolCallStatus.Timeout,
                                        DurationMs = 5000,
                                        Error = "upstream timed out",
                                        CreatedAt = "2026-08-26T09:15:31Z",
                                    },
                                    new ToolCall
                                    {
                                        Id = Tool2,
                                        ToolName = "search_hotels",
                                        Input = "{\"city\":\"Zermatt\"}",
                                        Status = ToolCallStatus.Success,
                                        DurationMs = 120,
                                        CreatedAt = "2026-08-26T09:15:37Z",
                                    },
                                },
                            },
                        },
                    },
                },
                HasMore = true,
            }, (TracePage)r!, strict: true),
            Query: new() { ["conversationId"] = Conv, ["limit"] = "1", ["offset"] = "2", ["userId"] = "alice" }),
        ["Reasoning.RecordStepAsync"] = new(
            async c => await c.Reasoning.RecordStepAsync(Conv, "Look up hotels", "search_hotels", "Found 3 hotels",
                traceId: Trace, metadata: SentMetadata()),
            r =>
            {
                var s = (AgentStep)r!;
                Assert.Equal((Step, Conv, (string?)Trace, (int?)1, "Look up hotels", "search_hotels", "Found 3 hotels"),
                    (s.Id, s.ConversationId, s.TraceId, s.StepNumber, s.Reasoning, s.ActionTaken, s.Result));
            },
            body => Assert.True(JsonNode.DeepEquals(
                new JsonObject
                {
                    ["conversationId"] = Conv,
                    ["traceId"] = Trace,
                    ["reasoning"] = "Look up hotels",
                    ["actionTaken"] = "search_hotels",
                    ["result"] = "Found 3 hotels",
                    ["metadata"] = new JsonObject { ["trip_id"] = "t-1" },
                },
                body), body!.ToJsonString())),
        ["Reasoning.RecordToolCallAsync"] = new(
            async c => await c.Reasoning.RecordToolCallAsync(Step, "search_hotels",
                new Dictionary<string, object?> { ["city"] = "Zermatt" }, "{\"count\":3}", durationMs: 120,
                messageId: Msg1, touchedEntityIds: [Ent2]),
            r =>
            {
                var t = (ToolCall)r!;
                Assert.Equal((Tool, "search_hotels", ToolCallStatus.Success), (t.Id, t.ToolName, t.Status));
            },
            Sent: body => Assert.True(JsonNode.DeepEquals(
                new JsonObject
                {
                    ["stepId"] = Step,
                    ["toolName"] = "search_hotels",
                    ["input"] = "{\"city\":\"Zermatt\"}",
                    ["output"] = "{\"count\":3}",
                    ["status"] = "success",
                    ["durationMs"] = 120,
                    ["messageId"] = Msg1,
                    ["touchedEntityIds"] = new JsonArray(Ent2),
                },
                body), body!.ToJsonString())),
        ["Reasoning.GetToolStatsAsync"] = new(
            async c => await c.Reasoning.GetToolStatsAsync("search_hotels"),
            r =>
            {
                var s = Assert.Single((List<ToolStats>)r!);
                Assert.Equal(("search_hotels", 3, 2, 1), (s.Name, s.TotalCalls, s.SuccessfulCalls, s.FailedCalls));
                Assert.Equal((0.6667, (double?)120.5), (s.SuccessRate, s.AvgDurationMs));
                Assert.Equal(T1, Property(s, "LastUsedAt"));
            },
            Query: new() { ["toolName"] = "search_hotels" }),
        ["Reasoning.GetSimilarTracesAsync"] = new(
            async c => await c.Reasoning.GetSimilarTracesAsync("Find a hotel in Zermatt", limit: 3, successOnly: false,
                minScore: 0.5, sessionId: Conv, userId: "alice"),
            r =>
            {
                var t = Assert.Single((List<ReasoningTrace>)r!);
                Assert.Equal(
                    (Trace, Conv, "Find a hotel in Zermatt", "Booked the Hotel Matterhorn", (bool?)true, T1, "2026-08-26T09:20:00Z"),
                    (t.Id, t.SessionId, t.Task, t.Outcome, t.Success, t.StartedAt, t.CompletedAt));
                var s = Assert.Single(t.Steps);
                Assert.Equal((Step, Trace, 1, "Look up hotels", "search_hotels", "Found 3 hotels"),
                    (s.Id, s.TraceId, s.StepNumber, s.Thought, s.Action, s.Observation));
                var call = Assert.Single(s.ToolCalls);
                Assert.Equal((Tool, "search_hotels", ToolCallStatus.Success, (int?)120),
                    (call.Id, call.ToolName, call.Status, call.DurationMs));
            },
            body =>
            {
                var sent = body!.AsObject();
                Assert.Equal(new[] { "conversationId", "limit", "minScore", "query", "successOnly", "userId" }, sent.Select(kv => kv.Key).Order());
                Assert.Equal(("Find a hotel in Zermatt", 3, false, 0.5, Conv, "alice"),
                    (sent["query"]!.GetValue<string>(), sent["limit"]!.GetValue<int>(), sent["successOnly"]!.GetValue<bool>(),
                        sent["minScore"]!.GetValue<double>(), sent["conversationId"]!.GetValue<string>(), sent["userId"]!.GetValue<string>()));
            }),
        ["Reasoning.SearchStepsAsync"] = new(
            async c => await c.Reasoning.SearchStepsAsync("hotels in Zermatt", limit: 5, successOnly: true, minScore: 0.5,
                userId: "alice"),
            r =>
            {
                var m = Assert.Single((List<StepMatch>)r!);
                Assert.Equal(((double?)0.88, "Find a hotel in Zermatt", "Booked the Hotel Matterhorn", (bool?)true),
                    (m.Score, m.Task, m.Outcome, m.Success));
                var s = m.Step;
                Assert.Equal((Step, Trace, (string?)Conv, 1, "Look up hotels", "search_hotels", "Found 3 hotels", (string?)T1),
                    (s.Id, s.TraceId, s.SessionId, s.StepNumber, s.Thought, s.Action, s.Observation, s.CreatedAt));
                Assert.Equal(new Dictionary<string, string> { ["model"] = "gpt-4o" }, s.Metadata);
                var call = Assert.Single(s.ToolCalls);
                Assert.Equal((Tool, "search_hotels", (string?)"{\"city\":\"Zermatt\"}", ToolCallStatus.Success, (int?)120, (string?)T1),
                    (call.Id, call.ToolName, call.Input, call.Status, call.DurationMs, call.CreatedAt));
            },
            body => Assert.True(JsonNode.DeepEquals(
                new JsonObject
                {
                    ["query"] = "hotels in Zermatt", ["limit"] = 5, ["successOnly"] = true, ["minScore"] = 0.5,
                    ["userId"] = "alice",
                },
                body), body!.ToJsonString())),
        ["Reasoning.LinkTraceToMessageAsync"] = new(
            async c => { await c.Reasoning.LinkTraceToMessageAsync(Trace, Msg1); return null; },
            Sent: body => Assert.True(JsonNode.DeepEquals(new JsonObject { ["messageId"] = Msg1 }, body), body!.ToJsonString())),
        ["Reasoning.ListStepsAsync"] = new(
            async c => await c.Reasoning.ListStepsAsync(Conv),
            r =>
            {
                var s = ((List<AgentStep>)r!)[0];
                Assert.Equal((Step, (string?)Trace, (int?)1, "Look up hotels", "search_hotels"),
                    (s.Id, s.TraceId, s.StepNumber, s.Reasoning, s.ActionTaken));
            }),
        ["Reasoning.ExplainStepAsync"] = new(
            async c => await c.Reasoning.ExplainStepAsync(Step),
            r =>
            {
                var s = (AgentStepExplanation)r!;
                Assert.Equal((Step, Conv, "search_hotels"), (s.Id, s.ConversationId, s.ActionTaken));
                Assert.Equal((Tool, "search_hotels"), (s.ToolCalls[0].Id, s.ToolCalls[0].ToolName));
                Assert.Equal((Ent2, "Zermatt"), (s.InfluencedEntities[0].Id, s.InfluencedEntities[0].Name));
            }),
        ["Reasoning.GetTraceByConversationAsync"] = new(
            async c => await c.Reasoning.GetTraceByConversationAsync(Conv),
            r =>
            {
                var t = (ConversationTrace)r!;
                Assert.Equal((Conv, Step, Tool, "search_hotels"), (t.ConversationId, t.Steps[0].Id, t.ToolCalls[0].Id, t.ToolCalls[0].ToolName));
                Assert.Equal(((string?)Trace, (int?)1), (t.Steps[0].TraceId, t.Steps[0].StepNumber));
            }),
        ["Reasoning.GetEntityProvenanceAsync"] = new(
            async c => await c.Reasoning.GetEntityProvenanceAsync(Ent2),
            r =>
            {
                var p = (EntityProvenance)r!;
                Assert.Equal((Ent2, Step, Conv), (p.EntityId, p.Steps[0].Id, p.Steps[0].ConversationId));
            }),

        // Query console
        ["Query.CypherAsync"] = new(
            async c => await c.Query.CypherAsync(
                "MATCH (e:Entity {userId: $user_id}) RETURN e.name AS entityName ORDER BY entityName",
                new Dictionary<string, object?> { ["user_id"] = "alice" }, offset: 1000),
            r =>
            {
                var result = (CypherResult)r!;
                Assert.Equal(new[] { "entityName" }, result.Columns);
                Assert.Equal(new Dictionary<string, string?> { ["entityName"] = "Alice" }, Strings(result.Rows[0]));
                Assert.Equal((1000, true, 1001), (result.Offset, result.HasMore, result.NextOffset));
            },
            body =>
            {
                Assert.Equal(new Dictionary<string, string?> { ["user_id"] = "alice" }, Strings(body!["params"]));
                Assert.Equal(1000, body["offset"]!.GetValue<int>());
            }),

        // Auth
        ["Auth.ListApiKeysAsync"] = new(
            async c => await c.Auth.ListApiKeysAsync(),
            r =>
            {
                var k = ((List<ApiKey>)r!)[0];
                Assert.Equal((Key, "ci", Ws), (k.Id, k.Label, k.WorkspaceId));
                Assert.Equal(new[] { "memory:read", "memory:write" }, k.Scopes);
                Assert.Equal((T1, "2026-11-24T09:15:30Z"), (k.CreatedAt, k.ExpiresAt));
            }),
        ["Auth.CreateApiKeyAsync"] = new(
            async c => await c.Auth.CreateApiKeyAsync("ci", ApiKeyCategory.Workspace, workspaceId: Ws, allowProvision: true,
                expiresInMinutes: 60),
            r =>
            {
                var k = (ApiKey)r!;
                Assert.Equal((Key, "nams_contract-created", "ci", Ws), (k.Id, k.Key, k.Label, k.WorkspaceId));
                Assert.Equal(ApiKeyCategory.Workspace, k.Category);
                Assert.Equal("2026-08-26T10:15:30Z", k.ExpiresAt);
            },
            body => Assert.True(JsonNode.DeepEquals(
                new JsonObject
                {
                    ["label"] = "ci", ["category"] = "workspace", ["workspaceId"] = Ws, ["allowProvision"] = true,
                    ["expiresInMinutes"] = 60,
                },
                body))),
        ["Auth.RevokeApiKeyAsync"] = new(
            async c => { await c.Auth.RevokeApiKeyAsync(Key); return null; }),
        ["Auth.RotateApiKeyAsync"] = new(
            async c => await c.Auth.RotateApiKeyAsync(Key),
            r =>
            {
                var k = (ApiKey)r!;
                Assert.Equal((Key, "nams_contract-rotated", "ci"), (k.Id, k.Key, k.Label));
                Assert.Equal("2026-08-26T10:45:30Z", k.ExpiresAt);
            }),
        ["Auth.RevealApiKeyAsync"] = new(
            async c => await c.Auth.RevealApiKeyAsync(Key),
            r =>
            {
                var k = (ApiKey)r!;
                Assert.Equal((Key, "nams_contract-revealed"), (k.Id, k.Key));
            }),
        ["Auth.RefreshAccessTokenAsync"] = new(
            async c => await c.Auth.RefreshAccessTokenAsync("contract-refresh"),
            r =>
            {
                var p = (AccessTokenPair)r!;
                Assert.Equal(("contract-access-token", "contract-refresh-token"), (p.AccessToken, p.RefreshToken));
                Assert.Null(Property(p, "ExpiresIn"));
            },
            body => Assert.Equal("""{"refresh_token":"contract-refresh"}""", body!.ToJsonString())),

        // Ontologies
        ["Ontology.ListAsync"] = new(
            async c => await c.Ontology.ListAsync(),
            r => AssertReads(FixtureJson("GET /v1/ontologies")["ontologies"]!, r)),
        ["Ontology.GetAsync"] = new(
            async c => await c.Ontology.GetAsync(Ont),
            r =>
            {
                var wire = FixtureJson("GET /v1/ontologies/{id}");
                AssertReads(new JsonObject
                {
                    ["record"] = wire["record"]!.DeepClone(),
                    ["versions"] = new JsonArray(VersionRead(wire["versions"]![0]!)),
                }, r);
            }),
        ["Ontology.GetVersionAsync"] = new(
            async c => await c.Ontology.GetVersionAsync(Ont, 2),
            r =>
            {
                var wire = FixtureJson("GET /v1/ontologies/{id}/versions/{revision}");
                var version = VersionRead(wire["version"]!);
                version["document"] = wire["ontology"]!.DeepClone();
                AssertReads(version, r);
            }),
        ["Ontology.GetActiveAsync"] = new(
            async c => await c.Ontology.GetActiveAsync(),
            r => AssertReads(new JsonObject
            {
                ["document"] = TravelWire().DeepClone(),
                ["validation_mode"] = "strict",
                ["revision"] = 2,
                ["ontology_id"] = Ont,
                ["version_id"] = Ver,
                ["schema_hash"] = "sha256:1f2e",
            }, r)),
        ["Ontology.CloneTemplateAsync"] = new(
            async c => await c.Ontology.CloneTemplateAsync("travel"),
            r => AssertReads(VersionRead(FixtureJson("POST /v1/ontologies/{id}/clone")), r)),
        ["Ontology.CreateAsync"] = new(
            async c => await c.Ontology.CreateAsync(Travel(), validationMode: "strict", message: "Add Guest"),
            r => AssertReads(VersionRead(FixtureJson("POST /v1/ontologies")), r),
            body => AssertSends(new JsonObject
            {
                ["ontology"] = TravelWire().DeepClone(), ["validation_mode"] = "strict", ["message"] = "Add Guest",
            }, body)),
        ["Ontology.UpdateAsync"] = new(
            async c => await c.Ontology.UpdateAsync(Ont, Travel(), validationMode: "strict", message: "Add Guest"),
            r => AssertReads(VersionRead(FixtureJson("PUT /v1/ontologies/{id}")), r),
            body => AssertSends(new JsonObject
            {
                ["ontology"] = TravelWire().DeepClone(), ["validation_mode"] = "strict", ["message"] = "Add Guest",
            }, body)),
        ["Ontology.ActivateAsync"] = new(
            async c => await c.Ontology.ActivateAsync(Ver),
            r => AssertReads(VersionRead(FixtureJson("POST /v1/ontologies/active")), r),
            body => AssertSends(new JsonObject { ["version_id"] = Ver }, body)),
        ["Ontology.DeleteAsync"] = new(
            async c => { await c.Ontology.DeleteAsync(Ont); return null; }),
        ["Ontology.ImportDocumentAsync"] = new(
            async c => await c.Ontology.ImportDocumentAsync(content: """{"nodes":[{"id":"n0","labels":["Hotel"]}]}""", format: "arrows"),
            r =>
            {
                var wire = FixtureJson("POST /v1/ontologies/import").AsObject();
                AssertReads(new JsonObject
                {
                    ["document"] = wire["ontology"]!.DeepClone(),
                    ["warnings"] = wire["warnings"]!.DeepClone(),
                    ["detected_format"] = "arrows",
                    ["suggested_name"] = "travel",
                }, r);
            },
            body => AssertSends(new JsonObject
            {
                ["content"] = """{"nodes":[{"id":"n0","labels":["Hotel"]}]}""", ["format"] = "arrows",
            }, body)),
        ["Ontology.DiffAsync"] = new(
            async c => await c.Ontology.DiffAsync(Ont, 1, 2),
            r =>
            {
                var expected = FixtureJson("GET /v1/ontologies/{id}/diff");
                // An entity type that NAMS sends without properties reads with none.
                expected["entity_types"]!["removed"]![0]!["properties"] = new JsonArray();
                AssertReads(expected, r);
            },
            Query: new() { ["from"] = "1", ["to"] = "2" }),
        ["Ontology.MigrateAsync"] = new(
            async c => await c.Ontology.MigrateAsync(Ont, Ver0, Ver,
                new List<TypeMapping> { new() { From = "Lodging", To = "Hotel", MatchBy = "property", ToPole = "Location" } },
                dryRun: true, batchSize: 500, dedupByName: true),
            r => AssertReads(FixtureJson("POST /v1/ontologies/{id}/migrate"), r),
            body => AssertSends(new JsonObject
            {
                ["spec"] = FixtureJson("POST /v1/ontologies/{id}/migrate")["spec"]!.DeepClone(),
            }, body)),
        ["Ontology.GetMigrationAsync"] = new(
            async c => await c.Ontology.GetMigrationAsync(Job),
            r => AssertReads(FixtureJson("GET /v1/ontologies/migrations/{job_id}"), r)),
        ["Ontology.ListPendingTypesAsync (GET /v1/ontologies/pending-types)"] = new(
            async c => await c.Ontology.ListPendingTypesAsync(),
            r => AssertReads(FixtureJson("GET /v1/ontologies/pending-types")["pending_types"]!, r)),
        ["Ontology.ListPendingTypesAsync (GET /v1/ontologies/{id}/pending-types)"] = new(
            async c => await c.Ontology.ListPendingTypesAsync(Ont),
            r => AssertReads(FixtureJson("GET /v1/ontologies/{id}/pending-types")["pending_types"]!, r),
            Path: $"/v1/ontologies/{Ont}/pending-types"),
        ["Ontology.MapPendingTypeAsync"] = new(
            async c => await c.Ontology.MapPendingTypeAsync(Ont, Lodge, "Hotel"),
            r => AssertReads(VersionRead(FixtureJson("POST /v1/ontologies/{id}/pending-types/{ptId}/map")), r),
            body => AssertSends(new JsonObject { ["target"] = "Hotel" }, body),
            Path: $"/v1/ontologies/{Ont}/pending-types/{Lodge}/map"),

        // Skills: each NAMS field under its snake_case name, and a null is null.
        ["Skills.GetCapabilitiesAsync"] = new(
            async c => await c.Skills.GetCapabilitiesAsync(),
            ReadsSkillFixture("GET /v1/skills/capabilities")),
        ["Skills.GenerateAsync"] = new(
            async c => await c.Skills.GenerateAsync(
                new SkillScope(SkillScopeType.Traces)
                {
                    TraceIds = [Trace], UserId = "alice", FocusEntityIds = [Ent1],
                },
                nameHint: "book-a-hotel", skillId: Skill, procedureFormat: SkillProcedureFormat.Graph),
            ReadsSkillFixture("POST /v1/skills/generate"),
            body => Assert.True(JsonNode.DeepEquals(
                new JsonObject
                {
                    ["scope"] = new JsonObject
                    {
                        ["type"] = "traces", ["traceIds"] = new JsonArray(Trace), ["userId"] = "alice",
                        ["focusEntityIds"] = new JsonArray(Ent1),
                    },
                    ["nameHint"] = "book-a-hotel", ["skillId"] = Skill, ["procedureFormat"] = "graph",
                },
                body), body!.ToJsonString())),
        ["Skills.GetRunAsync"] = new(
            async c => await c.Skills.GetRunAsync(Run),
            r =>
            {
                ReadsSkillFixture("GET /v1/skills/runs/{id}")(r);
                Assert.Null(((SkillRun)r!).SkillVersionId);
            }),
        ["Skills.ListAsync"] = new(
            async c => await c.Skills.ListAsync(),
            r =>
            {
                AssertReads(SkillFixture("GET /v1/skills")["skills"]!, r);
                var skills = (List<SkillSummary>)r!;
                Assert.Null(skills[1].DriftStaleClaims);
                Assert.Equal(3, skills.Count);
                var missing = skills[2];
                Assert.Equal("cancel-a-booking", missing.Name);
                Assert.Null(missing.LatestVersion);
                Assert.Null(missing.GroundingScore);
                Assert.Null(missing.ReviewStatus);
                Assert.Null(missing.DriftStaleClaims);
                Assert.Null(missing.DriftCheckedAt);
            }),
        ["Skills.GetAsync"] = new(
            async c => await c.Skills.GetAsync(Skill),
            ReadsSkillFixture("GET /v1/skills/{id}")),
        ["Skills.ReviewAsync"] = new(
            async c => await c.Skills.ReviewAsync(Skill, SkillReviewDecision.Approve, feedback: "Clear and grounded."),
            ReadsSkillFixture("POST /v1/skills/{id}/review"),
            body => Assert.Equal("""{"decision":"approve","feedback":"Clear and grounded."}""", body!.ToJsonString())),
        ["Skills.PublishAsync"] = new(
            async c => await c.Skills.PublishAsync(Skill),
            ReadsSkillFixture("POST /v1/skills/{id}/publish")),
        ["Skills.DeleteAsync"] = new(
            async c => await c.Skills.DeleteAsync(Skill),
            ReadsSkillFixture("DELETE /v1/skills/{id}")),
        ["Skills.ListPublishedAsync"] = new(
            async c => await c.Skills.ListPublishedAsync(),
            ReadsSkillFixture("GET /v1/skills/published")),
        // The fixture has no body: the zip's bytes are checked in the REST transport tests.
        ["Skills.DownloadAsync"] = new(
            async c => await c.Skills.DownloadAsync(Skill, version: SkillVersion),
            r => Assert.Empty((byte[])r!),
            Query: new() { ["version"] = SkillVersion }),
        ["Skills.VerifyAsync"] = new(
            async c => await c.Skills.VerifyAsync(Skill, version: SkillVersion),
            ReadsSkillFixture("GET /v1/skills/{id}/verify"),
            Query: new() { ["version"] = SkillVersion }),
        ["Skills.ExplainProvenanceAsync"] = new(
            async c => await c.Skills.ExplainProvenanceAsync(Skill, version: SkillVersion),
            ReadsSkillFixture("GET /v1/skills/{id}/explain-provenance"),
            Query: new() { ["version"] = SkillVersion }),
        ["Skills.GetDriftAsync"] = new(
            async c => await c.Skills.GetDriftAsync(Skill, version: SkillVersion),
            ReadsSkillFixture("GET /v1/skills/{id}/drift"),
            Query: new() { ["version"] = SkillVersion }),
        ["Skills.GetGovernanceAsync"] = new(
            async c => await c.Skills.GetGovernanceAsync(),
            ReadsSkillFixture("GET /v1/skills/governance")),
        ["Skills.PreviewEditAsync"] = new(
            async c => await c.Skills.PreviewEditAsync(Skill,
            [
                new SkillEditOp(SkillEditOpKind.EditCriterion, "step-001") { Criterion = "At least three hotels are found." },
                new SkillEditOp(SkillEditOpKind.Reorder, "step-002") { Position = 2 },
                new SkillEditOp(SkillEditOpKind.Retype, "step-002") { Kind = "description" },
                new SkillEditOp(SkillEditOpKind.Remove, "step-003"),
            ], version: SkillVersion),
            r =>
            {
                ReadsSkillFixture("POST /v1/skills/{id}/edit")(r);
                Assert.Null(((SkillEditPreview)r!).Errors);
            },
            body => AssertSends(JsonNode.Parse(
                $$"""
                {"ops":[
                  {"op":"edit_criterion","stepId":"step-001","criterion":"At least three hotels are found."},
                  {"op":"reorder","stepId":"step-002","position":2},
                  {"op":"retype","stepId":"step-002","kind":"description"},
                  {"op":"remove","stepId":"step-003"}],
                 "version":"{{SkillVersion}}"}
                """)!, body)),
        ["Skills.CommitEditAsync"] = new(
            async c => await c.Skills.CommitEditAsync(Skill, [new SkillEditOp(SkillEditOpKind.Remove, "step-003")]),
            ReadsSkillFixture("POST /v1/skills/{id}/edit/commit"),
            body => Assert.Equal("""{"ops":[{"op":"remove","stepId":"step-003"}]}""", body!.ToJsonString())),
        ["Skills.ExtractSubprocedureAsync"] = new(
            async c => await c.Skills.ExtractSubprocedureAsync(Skill, ["step-001", "step-002"], name: "search-and-book"),
            ReadsSkillFixture("POST /v1/skills/{id}/extract-subprocedure"),
            body => Assert.Equal("""{"stepIds":["step-001","step-002"],"name":"search-and-book"}""", body!.ToJsonString())),

        // Workspace
        ["Workspace.CreateAsync"] = new(
            async c => await c.Workspace.CreateAsync("travel-agents", deleteAfterMinutes: 60),
            r =>
            {
                var w = (Workspace)r!;
                Assert.Equal((Ws2, "travel-agents", "pending", "2026-08-26T10:15:30Z"), (w.Id, w.Name, w.Status, w.DeleteAt));
            },
            body => AssertJson("""{"name":"travel-agents","deleteAfterMinutes":60}""", body)),
        ["Workspace.ListAsync"] = new(
            async c => await c.Workspace.ListAsync(),
            r =>
            {
                var list = (List<Workspace>)r!;
                Assert.Equal(new (string, string, string?, string?, string?)[]
                    {
                        (Ws, "default", "active", "owner", "managed"), (Ws2, "travel-agents", null, null, "external"),
                    },
                    list.Select(w => (w.Id, w.Name, w.Status, w.Role, w.DbMode)));
            }),
        ["Workspace.GetAsync"] = new(
            async c => await c.Workspace.GetAsync(),
            r =>
            {
                var w = (Workspace)r!;
                Assert.Equal((Ws, "default", "error", "The database did not answer."), (w.Id, w.Name, w.Status, w.StatusMessage));
                Assert.Equal(("managed", null as string, T1, 30), (w.DbMode, w.Plan, w.CreatedAt, w.ManagedDbInactivityDays));
                Assert.Equal("2026-08-26T10:15:30Z", w.DeleteAt);
            }),
        ["Workspace.RenameAsync"] = new(
            async c => { await c.Workspace.RenameAsync("travel"); return null; },
            Sent: body => Assert.Equal("""{"name":"travel"}""", body!.ToJsonString())),
        ["Workspace.DeleteAsync"] = new(
            async c => { await c.Workspace.DeleteAsync(); return null; }),
        ["Workspace.ProvisionAsync"] = new(
            async c => await c.Workspace.ProvisionAsync("Jm9xk2Lr0a8Q"),
            r =>
            {
                var p = (ProvisionResult)r!;
                Assert.Equal(("restoring", false, false), (p.Status, p.Adopted, p.Retry));
            },
            body => Assert.Equal("""{"restoreFromArchive":"Jm9xk2Lr0a8Q"}""", body!.ToJsonString())),
        ["Workspace.ReprovisionAsync"] = new(
            async c => await c.Workspace.ReprovisionAsync("Jm9xk2Lr0a8Q"),
            r =>
            {
                var p = (ProvisionResult)r!;
                Assert.Equal(("provisioning", true, "The database is still starting. Call again to continue."), (p.Status, p.Retry, p.Message));
            },
            body => Assert.Equal("""{"restoreFromArchive":"Jm9xk2Lr0a8Q"}""", body!.ToJsonString())),
        ["Workspace.ListArchivesAsync"] = new(
            async c => await c.Workspace.ListArchivesAsync(),
            r =>
            {
                var a = Assert.Single((List<WorkspaceArchive>)r!);
                Assert.Equal(("Jm9xk2Lr0a8Q", "2026-10-01T03:00:00Z", "2026-10-31T03:00:00Z", 1520L, 3410L),
                    (a.Id, a.CreatedAt, a.ExpiresAt, a.Nodes, a.Relationships));
            }),
        ["Workspace.ListMembersAsync"] = new(
            async c => await c.Workspace.ListMembersAsync(),
            r =>
            {
                var list = (List<WorkspaceMember>)r!;
                Assert.Equal(new (string, string?, string?, string?, string?)[]
                    {
                        (Alice, "alice@example.com", "Alice", "owner", T1), (Ivy, null, null, "developer", T2),
                        ("auth0|65f1c2d4e5f6a7b8c9d0e1f3", "grace@example.com", "Grace", null, null),
                    },
                    list.Select(m => (m.Id, m.Email, m.Name, m.Role, m.JoinedAt)));
            }),
        ["Workspace.InviteMemberAsync"] = new(
            async c => await c.Workspace.InviteMemberAsync(InviteRole.Developer, email: "ivy@example.com"),
            r =>
            {
                var invite = (MemberInvite)r!;
                Assert.Equal(("invited", "inv_3f9a6c0d2b7e4f18a5c1", "https://memory.neo4jlabs.com/invite/inv_3f9a6c0d2b7e4f18a5c1"),
                    (invite.Status, invite.InviteToken, invite.InviteUrl));
                var i = invite.Invitation!;
                Assert.Equal((Inv, Ws, "default", "ivy@example.com", null as string, "developer", "pending"),
                    (i.Id, i.WorkspaceId, i.WorkspaceName, i.Email, i.InviteeUserId, i.Role, i.Status));
                Assert.Equal((Alice, "Alice", "2026-10-16T12:00:00Z", "2026-10-23T12:00:00Z"),
                    (i.InvitedBy, i.InvitedByName, i.CreatedAt, i.ExpiresAt));
            },
            body => Assert.True(JsonNode.DeepEquals(new JsonObject { ["email"] = "ivy@example.com", ["role"] = "developer" }, body))),
        ["Workspace.RemoveMemberAsync"] = new(
            async c => { await c.Workspace.RemoveMemberAsync(Ivy); return null; }),
        ["Workspace.ListInvitationsAsync"] = new(
            async c => await c.Workspace.ListInvitationsAsync(),
            r =>
            {
                var list = (List<WorkspaceInvitation>)r!;
                Assert.Equal(new[] { Inv, Inv2 }, list.Select(i => i.Id));
                Assert.Equal((null as string, Ivy, "viewer", "expired"), (list[1].Email, list[1].InviteeUserId, list[1].Role, list[1].Status));
            }),
        ["Workspace.RevokeInvitationAsync"] = new(
            async c => { await c.Workspace.RevokeInvitationAsync(Inv); return null; }),
        ["Workspace.ListMyInvitationsAsync"] = new(
            async c => await c.Workspace.ListMyInvitationsAsync(),
            r =>
            {
                var i = ((List<WorkspaceInvitation>)r!)[0];
                Assert.Equal((Inv, Ws2, "travel-agents", "pending"), (i.Id, i.WorkspaceId, i.WorkspaceName, i.Status));
            }),
        ["Workspace.AcceptInvitationAsync"] = new(
            async c => await c.Workspace.AcceptInvitationAsync(Inv),
            r =>
            {
                var i = (WorkspaceInvitation)r!;
                Assert.Equal((Inv, Ws2, "accepted", "developer"), (i.Id, i.WorkspaceId, i.Status, i.Role));
            }),
        ["Workspace.DeclineInvitationAsync"] = new(
            async c => { await c.Workspace.DeclineInvitationAsync(Inv); return null; }),
        ["Workspace.LeaveAsync"] = new(
            async c => { await c.Workspace.LeaveAsync(Ws2); return null; }),
        ["Workspace.GetDatabaseAsync"] = new(
            async c => await c.Workspace.GetDatabaseAsync(),
            r =>
            {
                var d = (DatabaseConfig)r!;
                Assert.Equal("managed", d.Mode);
                Assert.Null(d.Connection);
                var rw = d.Connections!.Rw!;
                Assert.Equal(("neo4j+s://abc123.databases.neo4j.io", "neo4j", "ws_rw", null as string),
                    (rw.Uri, rw.Database, rw.Username, rw.Password));
                Assert.Equal(["Rw"], typeof(DatabaseConnections).GetProperties().Select(p => p.Name));
                Assert.DoesNotContain("ExpiresAt", typeof(DatabaseConnection).GetProperties().Select(p => p.Name));
            }),
        ["Workspace.SwitchDatabaseAsync"] = new(
            async c => await c.Workspace.SwitchDatabaseAsync(DatabaseMode.External, External),
            r =>
            {
                var s = (DatabaseSwitch)r!;
                Assert.Equal(("managed", "active", true), (s.Mode, s.Status, s.Reused));
            },
            body => Assert.True(JsonNode.DeepEquals(new JsonObject
            {
                ["mode"] = "external",
                ["connection"] = new JsonObject
                {
                    ["uri"] = "neo4j+s://db.example.com", ["username"] = "nams", ["password"] = "external-password", ["database"] = "memory",
                },
            }, body))),
        ["Workspace.TestDatabaseConnectionAsync"] = new(
            async c => await c.Workspace.TestDatabaseConnectionAsync(
                new DatabaseConnectionInput("neo4j+s://db.example.com", "nams", "external-password")),
            r =>
            {
                var t = (DatabaseConnectionTest)r!;
                Assert.Equal((false, "connection failed"), (t.Success, t.Error));
            },
            body => Assert.True(JsonNode.DeepEquals(
                new JsonObject { ["uri"] = "neo4j+s://db.example.com", ["username"] = "nams", ["password"] = "external-password" }, body))),
        ["Workspace.RevealDatabaseCredentialsAsync"] = new(
            async c => await c.Workspace.RevealDatabaseCredentialsAsync(),
            r =>
            {
                var d = (DatabaseConfig)r!;
                Assert.Equal("external", d.Mode);
                Assert.Null(d.Connections);
                var conn = d.Connection!;
                Assert.Equal(("neo4j+s://db.example.com", "memory", "nams", "fixture-password"),
                    (conn.Uri, conn.Database, conn.Username, conn.Password));
            }),
        ["Workspace.GetResolutionConfigAsync"] = new(
            async c => await c.Workspace.GetResolutionConfigAsync(),
            r => MapsResolution(r, 0.78, true, 4)),
        ["Workspace.SetResolutionConfigAsync"] = new(
            async c => await c.Workspace.SetResolutionConfigAsync(new ResolutionConfig
            {
                ReviewThreshold = 0.8, TopK = 25, CorefMerge = false, VectorOverfetch = 6,
            }),
            r => MapsResolution(r, 0.8, false, 6),
            body => Assert.True(JsonNode.DeepEquals(new JsonObject
            {
                ["review_threshold"] = 0.8, ["top_k"] = 25, ["coref_merge"] = false, ["vector_overfetch"] = 6,
            }, body))),
        ["Workspace.GetRelationsConfigAsync"] = new(
            async c => await c.Workspace.GetRelationsConfigAsync(),
            r =>
            {
                var cfg = (RelationsConfig)r!;
                Assert.Equal((true, "RELATED_TO", 0.5), (cfg.Enabled, cfg.FallbackType, cfg.MinConfidence));
                Assert.Equal(new[] { "WORKS_AT", "LOCATED_IN" }, cfg.AllowedTypes);
                Assert.Equal(RelationDescriptions(), cfg.CustomDescriptions);
                Assert.Equal(new[] { "STAYS_AT" }, cfg.OntologyTypes);
                Assert.Equal(new[] { "WORKS_AT", "LOCATED_IN", "STAYS_AT" }, cfg.EffectiveAllowedTypes);
            }),
        ["Workspace.SetRelationsConfigAsync"] = new(
            async c => await c.Workspace.SetRelationsConfigAsync(new RelationsConfig
            {
                AllowedTypes = new() { "WORKS_AT" },
                CustomDescriptions = RelationDescriptions(),
                OntologyTypes = new() { "STAYS_AT" },
                EffectiveAllowedTypes = new() { "WORKS_AT", "STAYS_AT" },
            }),
            r =>
            {
                var cfg = (RelationsConfig)r!;
                Assert.Equal(new[] { "WORKS_AT" }, cfg.AllowedTypes);
                Assert.Equal(new[] { "WORKS_AT", "STAYS_AT" }, cfg.EffectiveAllowedTypes);
            },
            body => Assert.True(JsonNode.DeepEquals(new JsonObject
            {
                ["allowed_types"] = new JsonArray("WORKS_AT"),
                ["custom_descriptions"] = new JsonObject
                {
                    ["WORKS_AT"] = "Employment, current or past", ["located-in"] = "Kept as written",
                },
            }, body))),
        ["Reviews.ListAsync"] = new(
            async c => await c.Reviews.ListAsync(ReviewListStatus.Pending, ReviewBand.Similarity, limit: 2, offset: 4),
            r =>
            {
                var page = (ReviewPage)r!;
                Assert.Equal(2, page.Pairs.Count);
                Assert.Equivalent(new ReviewPair
                {
                    PairId = Pair, SourceId = Ent4, SourceName = "Alice Smith", SourceType = "PERSON",
                    TargetId = Ent1, TargetName = "Alice", TargetType = "PERSON",
                    Confidence = 0.86, Method = "fuzzy", Evidence = "Same first name, same trip",
                    CreatedAt = T1, Status = "pending", RelatedPairs = 1, MergeRelCount = 2,
                }, page.Pairs[0], strict: true);
                Assert.True(page.Truncated);
            },
            Query: new() { ["status"] = "pending", ["band"] = "similarity", ["limit"] = "2", ["offset"] = "4" }),
        ["Reviews.GetStatsAsync"] = new(
            async c => await c.Reviews.GetStatsAsync(),
            r =>
            {
                var stats = (ReviewStats)r!;
                Assert.Equivalent(new ReviewCounts
                {
                    Pending = 2, Confirmed = 3, Rejected = 1, Skipped = 1, PendingTypeConflict = 1, PendingSimilarity = 1,
                }, stats.Counts, strict: true);
                var conflict = Assert.Single(stats.TopTypeConflicts);
                Assert.Equal(("PERSON", "ORGANIZATION", 1), (conflict.SourceType, conflict.TargetType, conflict.Count));
                Assert.Equal(7, stats.ConfidenceDistribution.Count);
                Assert.Equal((0.99, 1), (stats.ConfidenceDistribution[0].Threshold, stats.ConfidenceDistribution[0].AtOrAbove));
            }),
        ["Reviews.DecideAsync"] = new(
            async c => await c.Reviews.DecideAsync(Ent4, Ent1, ReviewAction.Confirm, resolvedType: "PERSON"),
            r => Assert.Equivalent(new ReviewDecision
            {
                Status = "confirmed", SourceId = Ent4, TargetId = Ent1, MergedInto = Ent1, ResolvedType = "PERSON", ReviewedBy = Alice,
            }, r, strict: true),
            body => AssertJson($$"""{"sourceId":"{{Ent4}}","targetId":"{{Ent1}}","action":"confirm","resolvedType":"PERSON"}""", body),
            Path: $"/v1/reviews/{Pair}/decision"),
        ["Reviews.ReopenAsync"] = new(
            async c => await c.Reviews.ReopenAsync(Ent4, Ent1),
            r => Assert.Equivalent(new ReopenedReview
            {
                Status = "pending", SourceId = Ent4, TargetId = Ent1, ReversedMerge = true,
            }, r, strict: true),
            body => AssertJson($$"""{"sourceId":"{{Ent4}}","targetId":"{{Ent1}}"}""", body),
            Path: $"/v1/reviews/{Pair}/reopen"),
    };

    /// <summary>Asserts that the result is the fixture's body as it is.</summary>
    private static Action<object?> ReadsSkillFixture(string operation) => r => AssertReads(SkillFixture(operation), r);

    /// <summary>A Skills fixture as the SDK names its fields, without its nulls.</summary>
    private static JsonNode SkillFixture(string operation) => SnakeCase(FixtureJson(operation))!;

    private static JsonNode? SnakeCase(JsonNode? node) => node switch
    {
        JsonObject o => new JsonObject(o.Where(p => p.Value is not null).Select(p =>
            KeyValuePair.Create(p.Key == "$schema" ? "schema" : SnakeCase(p.Key), SnakeCase(p.Value)))),
        JsonArray a => new JsonArray(a.Select(SnakeCase).ToArray()),
        _ => node?.DeepClone(),
    };

    private static string SnakeCase(string name) =>
        string.Concat(name.Select(c => char.IsUpper(c) ? "_" + char.ToLowerInvariant(c) : c.ToString()));

    private static readonly Dictionary<string, string> Mapped = PinnedSpec.Coverage("csharp");

    public static IEnumerable<object[]> Methods() => Cases.Keys.OrderBy(k => k, StringComparer.Ordinal).Select(k => new object[] { k });

    [Fact]
    public void EachMethodThatCoverageMapsForCSharpHasAContractTest()
    {
        Assert.Equal(Mapped.Keys.OrderBy(k => k, StringComparer.Ordinal), Cases.Keys.OrderBy(k => k, StringComparer.Ordinal));
    }

    [Fact]
    public void NoOntologyMethodIsOneThatCoverageDoesNotMapForCSharp()
    {
        var methods = typeof(MemoryClient).GetProperty(nameof(MemoryClient.Ontology))!.PropertyType
            .GetMethods(BindingFlags.Public | BindingFlags.Instance | BindingFlags.DeclaredOnly)
            .Select(m => $"Ontology.{m.Name}")
            .ToList();
        Assert.Contains("Ontology.GetAsync", methods);
        // A method that sends two operations has a case for each, named after its operation.
        var mapped = Mapped.Keys.Select(k => k.Split(" (")[0]).ToHashSet();
        Assert.Empty(methods.Where(m => !mapped.Contains(m)));
    }

    [Theory]
    [MemberData(nameof(Methods))]
    public async Task Contract(string method)
    {
        var c = Cases[method];
        if (c.Gap != null) await Gap.Expect(c.Gap, () => Check(method, c));
        else await Check(method, c);
    }

    private static async Task Check(string method, Case c)
    {
        Assert.True(Mapped.TryGetValue(method, out var operation), $"coverage.json maps no operation to {method}");
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });
        var result = await c.Call(client);

        var requests = stub.Requests;
        Assert.NotEmpty(requests);
        Assert.Equal(operation, spec.OperationOf(requests[0]));
        foreach (var request in requests)
            Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        c.Sent?.Invoke(requests[0].Body == null ? null : JsonNode.Parse(requests[0].Body!));
        if (c.Query != null) Assert.Equal(c.Query, requests[0].QueryValues);
        if (c.Path != null) Assert.Equal(c.Path, requests[0].Path);

        var fixture = Fixture.For(operation!);
        Assert.Equal(new List<string>(), spec.ValidateResponse(operation!, fixture.Status, fixture.Body));
        c.Maps?.Invoke(result);
    }

    /// <summary>
    /// The reads that NAMS cuts off at a limit, or at its default when none is
    /// sent, report that they may have been cut off.
    /// </summary>
    public static IEnumerable<object?[]> TruncatedReads() => new[]
    {
        new object?[] { "GetConversationAsync at its limit", 2, true },
        new object?[] { "GetConversationAsync below NAMS's default of 50", null, false },
        new object?[] { "GetEntityGraphAsync as NAMS says, below its default of 250", null, true },
        new object?[] { "Reviews.ListAsync below NAMS's default of 50", null, false },
    };

    [Theory]
    [MemberData(nameof(TruncatedReads))]
    public async Task ReadsCutOffAtTheirLimitSaySo(string read, int? limit, bool truncated)
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        object result = read.StartsWith("GetConversationAsync")
            ? await client.ShortTerm.GetConversationAsync(Conv, limit)
            : read.StartsWith("Reviews.ListAsync")
                ? await client.Reviews.ListAsync(limit: limit)
                : await client.LongTerm.GetEntityGraphAsync(limit);

        var request = Assert.Single(stub.Requests);
        Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        var expectedQuery = limit == null ? new Dictionary<string, string>() : new() { ["limit"] = limit.ToString()! };
        Assert.Equal(expectedQuery, request.QueryValues);
        Assert.Equal(truncated, Property(result, "Truncated"));
    }

    [Theory]
    [InlineData(ReviewAction.MergeInto, "mergeInto")]
    [InlineData(ReviewAction.Skip, "skipReason")]
    public async Task ReviewsDecideAsyncSendsEachActionWithItsOwnField(ReviewAction action, string field)
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });
        var value = action == ReviewAction.MergeInto ? Ent3 : "Could be either";

        await (action == ReviewAction.MergeInto
            ? client.Reviews.DecideAsync(Ent4, Ent1, action, mergeInto: value)
            : client.Reviews.DecideAsync(Ent4, Ent1, action, skipReason: value));

        var request = Assert.Single(stub.Requests);
        Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        Assert.Equal($"/v1/reviews/{Pair}/decision", request.Path);
        AssertJson(new JsonObject
        {
            ["sourceId"] = Ent4, ["targetId"] = Ent1, ["action"] = action == ReviewAction.MergeInto ? "merge_into" : "skip", [field] = value,
        }.ToJsonString(), JsonNode.Parse(request.Body!));
    }

    /// <summary>
    /// Without a canonical name the merge is one request. With one, a PUT names
    /// the entity that remains, which NAMS may have resolved from the target.
    /// </summary>
    [Theory]
    [InlineData(null)]
    [InlineData("Alice Smith")]
    public async Task MergeDuplicateEntitiesAsyncSendsOneOperationAfterTheOther(string? canonicalName)
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });
        var target = canonicalName == null ? Ent1 : Ent3;

        var e = await client.LongTerm.MergeDuplicateEntitiesAsync(Ent2, target, canonicalName);

        var requests = stub.Requests;
        foreach (var request in requests)
            Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        var expected = new List<(string?, string, string)> { ("POST /v1/entities/{id}/merge", $"/v1/entities/{Ent2}/merge", $"{{\"targetId\":\"{target}\"}}") };
        if (canonicalName != null)
            expected.Add(("PUT /v1/entities/{id}", $"/v1/entities/{Ent1}", "{\"name\":\"Alice Smith\"}"));
        Assert.Equal(expected, requests.Select(r => (spec.OperationOf(r), r.Path, JsonNode.Parse(r.Body!)!.ToJsonString())).ToList());
        Assert.Equal((Ent1, canonicalName ?? "Alice"), (e.Id, e.Name));
    }

    // The coverage manifest maps POST /v1/reasoning/steps to Reasoning.RecordStepAsync.
    [Fact]
    public async Task AddStepAsyncSendsTheStepUnderItsTrace()
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        var step = await client.Reasoning.AddStepAsync(Trace, thought: "Look up hotels", action: "search_hotels", observation: "Found 3 hotels");

        var request = Assert.Single(stub.Requests);
        Assert.Equal("POST /v1/reasoning/steps", spec.OperationOf(request));
        Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        Assert.Equal(
            $"{{\"traceId\":\"{Trace}\",\"reasoning\":\"Look up hotels\",\"actionTaken\":\"search_hotels\",\"result\":\"Found 3 hotels\"}}",
            JsonNode.Parse(request.Body!)!.ToJsonString());
        Assert.Equal(
            (Step, Trace, 1, "Look up hotels", "search_hotels", "Found 3 hotels"),
            (step.Id, step.TraceId, step.StepNumber, step.Thought, step.Action, step.Observation));
        Assert.Empty(step.ToolCalls);
    }

    [Theory]
    [InlineData(null, "search_hotels", "thought")]
    [InlineData("", "search_hotels", "thought")]
    [InlineData("Look up hotels", null, "action")]
    [InlineData("Look up hotels", "", "action")]
    public async Task AddStepAsyncRefusesAStepWithNoThoughtOrActionBeforeAnyRequest(string? thought, string? action, string missing)
    {
        using var stub = new ContractStub(PinnedSpec.Instance);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        var error = await Assert.ThrowsAsync<ValidationException>(() => client.Reasoning.AddStepAsync(Trace, thought, action));

        Assert.Contains(missing, error.Message);
        Assert.Empty(stub.Requests);
    }

    public static readonly TheoryData<string, int> MinutesThatNamsDoesNotServe = new()
    {
        { "create_api_key", -5 }, { "create_api_key", 0 }, { "create_api_key", 4 }, { "create_api_key", 1441 },
        { "create_workspace", -5 }, { "create_workspace", 0 }, { "create_workspace", 4 }, { "create_workspace", 1441 },
    };

    [Theory]
    [MemberData(nameof(MinutesThatNamsDoesNotServe))]
    public async Task MinutesThatNamsDoesNotServeAreRefusedBeforeAnyRequest(string method, int minutes)
    {
        using var stub = new ContractStub(PinnedSpec.Instance);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });
        var (param, call) = method switch
        {
            "create_api_key" => ("expires_in_minutes",
                (Func<Task>)(() => client.Auth.CreateApiKeyAsync("ci", ApiKeyCategory.Admin, expiresInMinutes: minutes))),
            _ => ("delete_after_minutes", () => client.Workspace.CreateAsync("travel", deleteAfterMinutes: minutes)),
        };

        var error = await Assert.ThrowsAsync<ValidationException>(call);

        Assert.Equal($"Method '{method}' needs '{param}' from 5 to 1440 on the REST transport: NAMS requires it.", error.Message);
        Assert.Empty(stub.Requests);
    }

    public static readonly TheoryData<Func<MemoryClient, Task>, string> CallsWithMinutes = new()
    {
        { c => c.Auth.CreateApiKeyAsync("ci", ApiKeyCategory.Admin, expiresInMinutes: 5), """{"label":"ci","category":"admin","expiresInMinutes":5}""" },
        { c => c.Auth.CreateApiKeyAsync("ci", ApiKeyCategory.Admin, expiresInMinutes: 1440), """{"label":"ci","category":"admin","expiresInMinutes":1440}""" },
        { c => c.Auth.CreateApiKeyAsync("ci", ApiKeyCategory.Lifecycle), """{"label":"ci","category":"lifecycle"}""" },
        { c => c.Workspace.CreateAsync("travel", deleteAfterMinutes: 5), """{"name":"travel","deleteAfterMinutes":5}""" },
        { c => c.Workspace.CreateAsync("travel", deleteAfterMinutes: 1440), """{"name":"travel","deleteAfterMinutes":1440}""" },
        { c => c.Workspace.CreateAsync("travel"), """{"name":"travel"}""" },
    };

    [Theory]
    [MemberData(nameof(CallsWithMinutes))]
    public async Task MinutesAreSentOnlyWhenTheyAreSet(Func<MemoryClient, Task> call, string body)
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        await call(client);

        var request = Assert.Single(stub.Requests);
        Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        AssertJson(body, JsonNode.Parse(request.Body!));
    }

    [Theory]
    [InlineData(0)]
    [InlineData(4)]
    public async Task GetRelatedEntitiesAsyncRefusesADepthThatNamsDoesNotWalkBeforeAnyRequest(int depth)
    {
        using var stub = new ContractStub(PinnedSpec.Instance);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        var error = await Assert.ThrowsAsync<ValidationException>(() => client.LongTerm.GetRelatedEntitiesAsync(Ent1, depth: depth));

        Assert.Equal("Method 'get_related_entities' needs 'depth' from 1 to 3 on the REST transport: NAMS requires it.", error.Message);
        Assert.Empty(stub.Requests);
    }

    [Theory]
    [InlineData(0)]
    [InlineData(4)]
    public async Task ExpandGraphAsyncRefusesADepthThatNamsDoesNotWalkBeforeAnyRequest(int depth)
    {
        using var stub = new ContractStub(PinnedSpec.Instance);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        var error = await Assert.ThrowsAsync<ValidationException>(() => client.LongTerm.ExpandGraphAsync(Ent1, depth: depth));

        Assert.Equal("Method 'expand_graph' needs 'depth' from 1 to 3 on the REST transport: NAMS requires it.", error.Message);
        Assert.Empty(stub.Requests);
    }

    [Fact]
    public async Task ExpandGraphAsyncSendsNoDepthWhenNoneIsGiven()
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        await client.LongTerm.ExpandGraphAsync(Ent1);

        var request = Assert.Single(stub.Requests);
        Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        AssertJson($$"""{"nodeId":"{{Ent1}}","loadedIds":[]}""", JsonNode.Parse(request.Body!));
    }

    [Fact]
    public async Task GetRelatedEntitiesAsyncSendsDepth1WhenNoneIsGiven()
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        await client.LongTerm.GetRelatedEntitiesAsync(Ent1);

        var request = Assert.Single(stub.Requests);
        Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        Assert.Equal("1", Assert.Single(request.QueryValues, q => q.Key == "depth").Value);
    }

    [Theory]
    [InlineData(0.0)]
    [InlineData(-0.5)]
    [InlineData(1.5)]
    public async Task AddRelationshipAsyncRefusesAConfidenceOutsideTheRangeOfNamsBeforeAnyRequest(double confidence)
    {
        using var stub = new ContractStub(PinnedSpec.Instance);
        await using var client = RestClient(stub);

        var error = await Assert.ThrowsAsync<ValidationException>(() =>
            client.LongTerm.AddRelationshipAsync(Ent1, Ent2, "VISITED", confidence: confidence));

        Assert.Equal("AddRelationshipAsync: confidence must be above 0 and at most 1", error.Message);
        Assert.Empty(stub.Requests);
    }

    [Theory]
    [InlineData(0.0)]
    [InlineData(-0.5)]
    [InlineData(1.5)]
    public async Task BulkAddRelationshipsAsyncRefusesAnItemWithAConfidenceOutsideTheRangeOfNamsBeforeAnyRequest(double confidence)
    {
        using var stub = new ContractStub(PinnedSpec.Instance);
        await using var client = RestClient(stub);

        var error = await Assert.ThrowsAsync<ValidationException>(() => client.LongTerm.BulkAddRelationshipsAsync(new[]
        {
            new NewRelationship { SourceId = Ent1, TargetId = Ent2, RelationshipType = "VISITED", Confidence = 0.8 },
            new NewRelationship { SourceId = Ent1, TargetId = Ent3, RelationshipType = "admires", Confidence = confidence },
        }));

        Assert.Equal("BulkAddRelationshipsAsync: confidence must be above 0 and at most 1", error.Message);
        Assert.Empty(stub.Requests);
    }

    [Fact]
    public async Task AConfidenceOf1AndOneJustAbove0AreSent()
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = RestClient(stub);

        await client.LongTerm.AddRelationshipAsync(Ent1, Ent2, "VISITED", confidence: 1);
        await client.LongTerm.BulkAddRelationshipsAsync(new[]
        {
            new NewRelationship { SourceId = Ent1, TargetId = Ent2, RelationshipType = "VISITED", Confidence = 1 },
            new NewRelationship { SourceId = Ent1, TargetId = Ent3, RelationshipType = "admires", Confidence = 0.001 },
        });

        Assert.Equal(2, stub.Requests.Count);
        Assert.All(stub.Requests, request => Assert.Equal(new List<string>(), spec.ValidateRequest(request)));
        AssertJson($$"""{"sourceId":"{{Ent1}}","targetId":"{{Ent2}}","relationshipType":"VISITED","confidence":1}""",
            JsonNode.Parse(stub.Requests[0].Body!));
        AssertJson($$"""
            {"relationships":[
              {"sourceId":"{{Ent1}}","targetId":"{{Ent2}}","relationshipType":"VISITED","confidence":1},
              {"sourceId":"{{Ent1}}","targetId":"{{Ent3}}","relationshipType":"admires","confidence":0.001}
            ]}
            """, JsonNode.Parse(stub.Requests[1].Body!));
    }

    private static MemoryClient RestClient(ContractStub stub) => new(new MemoryClientOptions
    {
        Endpoint = stub.Url + "/v1",
        ApiKey = "nams_contract-test",
        Transport = TransportMode.Rest,
    });

    // NAMS answers 404 for an unknown entity, or one outside the user's memory.
    [Fact]
    public async Task GetRelatedEntitiesAsyncThrowsTheNotFoundOfNams()
    {
        const string notFound = """{"error":"entity not found"}""";
        Assert.Equal(new List<string>(), PinnedSpec.Instance.ValidateResponse("GET /v1/entities/{id}/related", 404, notFound));
        using var server = new Integration.OneReplyServer(404, notFound);
        using var client = server.Client();

        var error = await Assert.ThrowsAsync<NotFoundException>(() => client.LongTerm.GetRelatedEntitiesAsync(Ent1, userId: "alice"));

        Assert.Equal("get_related_entities failed: HTTP 404: entity not found", error.Message);
    }

    // The session's route takes no user; POST /v1/messages/search takes both.
    [Fact]
    public async Task SearchMessagesAsyncWithASessionAndAUserSearchesThroughMessagesSearch()
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        var messages = await client.ShortTerm.SearchMessagesAsync("hotels", Conv, 5, userId: "alice");

        var request = Assert.Single(stub.Requests);
        Assert.Equal("POST /v1/messages/search", spec.OperationOf(request));
        Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        Assert.Equal($$"""{"query":"hotels","limit":5,"conversationId":"{{Conv}}","userId":"alice"}""",
            JsonNode.Parse(request.Body!)!.ToJsonString());
        Assert.Equal(Msg1, messages[0].Id);
    }

    [Fact]
    public async Task ListTracesAsyncWithoutALimitSendsNone()
    {
        using var stub = new ContractStub(PinnedSpec.Instance);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        var page = await client.Reasoning.ListTracesAsync();

        var request = Assert.Single(stub.Requests);
        Assert.Empty(request.QueryValues);
        Assert.Single(page.Traces);
    }

    [Fact]
    public async Task ListConversationsAsyncReadsOnePage()
    {
        using var stub = new ContractStub(PinnedSpec.Instance);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        var page = await client.ShortTerm.ListConversationsAsync();

        var request = Assert.Single(stub.Requests);
        Assert.Empty(request.QueryValues);
        Assert.Single(page.Conversations);
    }

    public static TheoryData<string, Func<MemoryClient, Task>, string> RefusedWorkspaceCalls => new()
    {
        { "InviteMemberAsync with neither email nor user id", c => c.Workspace.InviteMemberAsync(InviteRole.Developer), "user_id" },
        { "InviteMemberAsync with an empty email", c => c.Workspace.InviteMemberAsync(InviteRole.Developer, email: ""), "user_id" },
        {
            "InviteMemberAsync with both email and user id",
            c => c.Workspace.InviteMemberAsync(InviteRole.Developer, email: "ivy@example.com", userId: Ivy), "user_id"
        },
        { "SwitchDatabaseAsync to external without its connection", c => c.Workspace.SwitchDatabaseAsync(DatabaseMode.External), "connection" },
    };

    [Theory]
    [MemberData(nameof(RefusedWorkspaceCalls))]
    public async Task WorkspaceRefusesACallWithoutWhatNamsRequiresBeforeAnyRequest(string _, Func<MemoryClient, Task> call, string missing)
    {
        using var stub = new ContractStub(PinnedSpec.Instance);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        var refused = await Assert.ThrowsAsync<ValidationException>(() => call(client));

        Assert.Contains(missing, refused.Message);
        Assert.Empty(stub.Requests);
    }

    [Fact]
    public async Task SwitchDatabaseAsyncReadsThe202OfAManagedDatabaseThatIsStillStarting()
    {
        const string accepted = """
            {"mode":"managed","status":"provisioning","retry":true,
             "message":"Switched to managed; the database is still starting. Call POST /v1/workspace/provision to continue."}
            """;
        Assert.Equal(new List<string>(), PinnedSpec.Instance.ValidateResponse("PUT /v1/workspace/database", 202, accepted));
        using var server = new Integration.OneReplyServer(202, accepted);
        using var client = server.Client();

        var result = await client.Workspace.SwitchDatabaseAsync(DatabaseMode.Managed);

        Assert.Equal(("managed", "provisioning", true), (result.Mode, result.Status, result.Retry));
        Assert.Equal("Switched to managed; the database is still starting. Call POST /v1/workspace/provision to continue.",
            result.Message);
    }

    public static TheoryData<string, Func<MemoryClient, Task>, string> WorkspaceCallsWithoutAnOption => new()
    {
        { "InviteMemberAsync by user id", c => c.Workspace.InviteMemberAsync(InviteRole.Viewer, userId: Ivy), $$"""{"user_id":"{{Ivy}}","role":"viewer"}""" },
        { "SwitchDatabaseAsync to managed", c => c.Workspace.SwitchDatabaseAsync(DatabaseMode.Managed), """{"mode":"managed"}""" },
        { "ProvisionAsync without a snapshot", c => c.Workspace.ProvisionAsync(), "{}" },
    };

    [Theory]
    [MemberData(nameof(WorkspaceCallsWithoutAnOption))]
    public async Task WorkspaceSendsOnlyWhatACallGives(string _, Func<MemoryClient, Task> call, string body)
    {
        var spec = PinnedSpec.Instance;
        using var stub = new ContractStub(spec);
        await using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = stub.Url + "/v1",
            ApiKey = "nams_contract-test",
            Transport = TransportMode.Rest,
        });

        await call(client);

        var request = Assert.Single(stub.Requests);
        Assert.Equal(new List<string>(), spec.ValidateRequest(request));
        Assert.True(JsonNode.DeepEquals(JsonNode.Parse(body), JsonNode.Parse(request.Body!)));
    }
}
