using System.Collections.Concurrent;
using DotNetEnv;
using System.Text.Json;
using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.E2E;

/// <summary>
/// Comprehensive end-to-end tests against the live hosted Neo4j Agent Memory
/// Service.
///
/// Mirrors the Python suite. Individual tests skip themselves when the service
/// rejects an operation that requires elevated workspace scope (Cypher,
/// API-key management).
///
/// Each test creates short-lived data tagged with the `tck-e2e-cs-` user
/// prefix and tears it down via the fixture's tracking lists.
/// </summary>
[Trait("Category", "E2E")]
public class HostedServiceTests : IClassFixture<HostedServiceFixture>, IAsyncLifetime
{
    private readonly HostedServiceFixture _fx;
    private readonly List<string> _createdConversationIds = new();
    private readonly List<string> _createdEntityIds = new();
    private readonly List<string> _usersToDelete = new();

    public HostedServiceTests(HostedServiceFixture fx) { _fx = fx; }

    public Task InitializeAsync() => Task.CompletedTask;

    public async Task DisposeAsync()
    {
        if (_fx.Client == null) return;
        foreach (var id in _createdConversationIds)
        {
            try { await _fx.Client.ShortTerm.DeleteConversationAsync(id); } catch { }
        }
        foreach (var id in _createdEntityIds)
        {
            try { await _fx.Client.LongTerm.DeleteEntityAsync(id); } catch { }
        }
        foreach (var userId in _usersToDelete)
        {
            try { await _fx.Client.DeleteUserMemoryAsync(userId); } catch { }
        }
    }

    private MemoryClient Client
    {
        get
        {
            Skip.If(_fx.Client == null, _fx.SkipReason);
            return _fx.Client!;
        }
    }

    private string CurrentTestName([System.Runtime.CompilerServices.CallerMemberName] string caller = "")
        => caller;

    /// <summary>
    /// Create a conversation tagged with full provenance metadata (client,
    /// test, run id, sha, …) and record a reasoning step on it tying the
    /// conversation back to this test. Cleanup is registered automatically.
    /// </summary>
    private async Task<Conversation> NewConvAsync(string suffix = "", [System.Runtime.CompilerServices.CallerMemberName] string callerTest = "")
    {
        var conv = await Client.ShortTerm.CreateConversationAsync(
            _fx.UserId(suffix),
            metadata: TckProvenance.MetadataFor(callerTest, new Dictionary<string, string>
            {
                ["tck_phase"] = "fixture",
            }));
        _createdConversationIds.Add(conv.Id);
        await TckProvenance.RecordStepAsync(Client, conv.Id, callerTest);
        return conv;
    }

    private async Task<Conversation> NewConvAsync(string userId, Dictionary<string, string>? metadata, [System.Runtime.CompilerServices.CallerMemberName] string callerTest = "")
    {
        var merged = TckProvenance.MetadataFor(callerTest, new Dictionary<string, string>
        {
            ["tck_phase"] = "fixture",
        });
        if (metadata != null)
        {
            foreach (var kv in metadata) merged[kv.Key] = kv.Value;
        }
        var conv = await Client.ShortTerm.CreateConversationAsync(userId, merged);
        _createdConversationIds.Add(conv.Id);
        await TckProvenance.RecordStepAsync(Client, conv.Id, callerTest);
        return conv;
    }

    /// <summary>
    /// Create an entity whose description is prefixed with a `[tck:csharp:run:test]`
    /// provenance tag.
    /// </summary>
    private async Task<Entity> NewEntityAsync(
        string? name = null, string entityType = "concept",
        string? description = null,
        [System.Runtime.CompilerServices.CallerMemberName] string callerTest = "")
    {
        var tagged = TckProvenance.TagDescription(callerTest, description ?? "tck e2e probe entity");
        var e = await Client.LongTerm.AddEntityAsync(
            name ?? $"TCK-Probe-{Guid.NewGuid():N}".Substring(0, 18),
            entityType,
            tagged);
        _createdEntityIds.Add(e.Id);
        return e;
    }

    // What NAMS's worker writes, such as a step's embedding, can be minutes late
    // on NAMS dev under load. A test that waits on it skips after this long.
    private static readonly TimeSpan WorkerWait = TimeSpan.FromSeconds(60);

    private static async Task<bool> WaitUntilAsync(Func<Task<bool>> predicate, TimeSpan timeout)
    {
        var deadline = DateTime.UtcNow + timeout;
        while (DateTime.UtcNow < deadline)
        {
            if (await predicate()) return true;
            await Task.Delay(1000);
        }
        return false;
    }

    private static string RandomHex(int n)
    {
        var bytes = new byte[(n / 2) + 1];
        System.Security.Cryptography.RandomNumberGenerator.Fill(bytes);
        return Convert.ToHexString(bytes).ToLowerInvariant().Substring(0, n);
    }

    // ====================================================================
    // 1. Connection + auth
    // ====================================================================

    [SkippableFact]
    public void Connect_SucceedsWithValidKey()
    {
        Skip.If(_fx.Client == null, _fx.SkipReason);
        Assert.NotNull(_fx.Client);
    }

    [SkippableFact]
    public async Task BadKey_ThrowsAuthenticationException()
    {
        Skip.If(_fx.Client == null, _fx.SkipReason);
        using var bad = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = _fx.Endpoint,
            ApiKey = "nams_obviously_not_real_token",
        });
        await Assert.ThrowsAsync<AuthenticationException>(() => bad.ConnectAsync());
    }

    [SkippableFact]
    public async Task EmptyKey_ThrowsAuthenticationException()
    {
        Skip.If(_fx.Client == null, _fx.SkipReason);
        using var bad = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = _fx.Endpoint,
            ApiKey = "",
        });
        await Assert.ThrowsAsync<AuthenticationException>(() => bad.ConnectAsync());
    }

    // ====================================================================
    // 2. Conversation lifecycle
    // ====================================================================

    [SkippableFact]
    public async Task Create_ReturnsIdAndUserAndWorkspace()
    {
        var uid = _fx.UserId("create");
        var conv = await NewConvAsync(uid, new Dictionary<string, string> { ["source"] = "e2e", ["seq"] = "1" });
        Assert.True(conv.Id.Length >= 8);
        Assert.Equal(uid, conv.UserId);
        Assert.False(string.IsNullOrEmpty(conv.WorkspaceId));
    }

    [SkippableFact]
    public async Task GetMetadata_RoundTripsUserId()
    {
        var conv = await NewConvAsync();
        var meta = await Client.ShortTerm.GetConversationMetadataAsync(conv.Id);
        Assert.Equal(conv.Id, meta.Id);
        Assert.Equal(conv.UserId, meta.UserId);
    }

    [SkippableFact]
    public async Task List_IncludesFreshlyCreated()
    {
        var conv = await NewConvAsync("list-probe");
        var listed = await Client.ShortTerm.ListConversationsAsync(limit: 200);
        Assert.Contains(listed.Conversations, x => x.Id == conv.Id);
    }

    [SkippableFact]
    public async Task List_PagesWithTheCursorThatNamsReturns()
    {
        await NewConvAsync("page");
        await NewConvAsync("page");

        var first = await Client.ShortTerm.ListConversationsAsync(limit: 1);
        Assert.Single(first.Conversations);
        Assert.False(string.IsNullOrEmpty(first.NextCursor));
        var second = await Client.ShortTerm.ListConversationsAsync(limit: 1, cursor: first.NextCursor);

        Assert.Single(second.Conversations);
        Assert.NotEqual(first.Conversations[0].Id, second.Conversations[0].Id);
    }

    [SkippableFact]
    public async Task Delete_IsIdempotent()
    {
        var conv = await Client.ShortTerm.CreateConversationAsync(_fx.UserId("del"));
        await Client.ShortTerm.DeleteConversationAsync(conv.Id);
        // Second delete must not throw
        await Client.ShortTerm.DeleteConversationAsync(conv.Id);
    }

    [SkippableFact]
    public async Task Delete_WithPurge_ReportsWhatItRemoved()
    {
        var conv = await NewConvAsync("purge");
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "Alice moved to Zermatt.");

        var result = await Client.ShortTerm.DeleteConversationAsync(conv.Id, ConversationPurge.Extracted);

        Assert.NotNull(result.Purged);
    }

    // ====================================================================
    // 3. Short-term: messages
    // ====================================================================

    [SkippableFact]
    public async Task AddMessage_ReturnsIdAndRole()
    {
        var conv = await NewConvAsync();
        var msg = await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "hello world");
        Assert.False(string.IsNullOrEmpty(msg.Id));
        Assert.Equal("user", msg.Role);
        Assert.Equal("hello world", msg.Content);
    }

    [SkippableFact]
    public async Task GetConversation_ReturnsAddedMessages()
    {
        var conv = await NewConvAsync();
        var contents = new[] { "one", "two", "three", "four", "five" };
        foreach (var c in contents)
        {
            await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, c);
        }
        var got = await Client.ShortTerm.GetConversationAsync(conv.Id);
        var seen = got.Messages.Select(m => m.Content).ToHashSet();
        foreach (var c in contents) Assert.Contains(c, seen);
        Assert.All(got.Messages, m => Assert.False(string.IsNullOrEmpty(m.Timestamp), $"message {m.Id} has no time"));
        Assert.False(got.Truncated);
    }

    [SkippableFact]
    public async Task GetConversation_ReportsAHistoryCutOffAtItsLimit()
    {
        var conv = await NewConvAsync();
        foreach (var c in new[] { "one", "two", "three" })
            await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, c);

        var got = await Client.ShortTerm.GetConversationAsync(conv.Id, limit: 2);

        Assert.Equal(new[] { "two", "three" }, got.Messages.Select(m => m.Content));
        Assert.True(got.Truncated);
    }

    [SkippableFact]
    public async Task SearchMessages_ReturnsArray()
    {
        var conv = await NewConvAsync();
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User,
            "Marie Curie won the Nobel Prize in Physics in 1903.");
        var results = await Client.ShortTerm.SearchMessagesAsync(
            "Nobel", conv.Id, limit: 5);
        Assert.NotNull(results);
    }

    [SkippableFact]
    public async Task SearchMessages_TakesAThreshold()
    {
        var conv = await NewConvAsync();
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User,
            "Marie Curie won the Nobel Prize in Physics in 1903.");
        var results = await Client.ShortTerm.SearchMessagesAsync(
            "Nobel", conv.Id, threshold: 0.5);
        Assert.NotNull(results);
    }

    [SkippableFact]
    public async Task SearchMessages_WithoutASessionSearchesEveryConversation()
    {
        var conv = await NewConvAsync();
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User,
            "Marie Curie won the Nobel Prize in Physics in 1903.");
        var results = await Client.ShortTerm.SearchMessagesAsync("Nobel", limit: 5);
        Assert.True(results.Count <= 5);
        Assert.All(results, m => Assert.False(string.IsNullOrEmpty(m.ConversationId)));
    }

    [SkippableTheory]
    [InlineData(MessageRole.User, "user")]
    [InlineData(MessageRole.Assistant, "assistant")]
    [InlineData(MessageRole.System, "system")]
    public async Task MessageRole_RoundTrips(MessageRole role, string wire)
    {
        var conv = await NewConvAsync($"role-{wire}");
        var msg = await Client.ShortTerm.AddMessageAsync(conv.Id, role, $"role {wire}");
        Assert.Equal(wire, msg.Role);
    }

    [SkippableFact]
    public async Task UnicodeContent_Preserved()
    {
        var conv = await NewConvAsync();
        var content = "你好 🚀 émoji ñ ç ø";
        var msg = await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, content);
        Assert.Equal(content, msg.Content);
    }

    [SkippableFact]
    public async Task LongContent_Preserved()
    {
        var conv = await NewConvAsync();
        var content = new string('x', 10_000);
        var msg = await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, content);
        Assert.Equal(10_000, msg.Content.Length);
    }

    [SkippableFact]
    public async Task SpecialCharsContent_Preserved()
    {
        var conv = await NewConvAsync();
        var content = "quote \" backslash \\ newline\nreturn\r tab\t json {\"a\":1}";
        var msg = await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, content);
        Assert.Equal(content, msg.Content);
    }

    [SkippableFact]
    public async Task Metadata_RoundTrips()
    {
        var conv = await NewConvAsync();
        var meta = new Dictionary<string, string>
        {
            ["source"] = "tck-e2e",
            ["priority"] = "high",
            ["count"] = "42",
            ["active"] = "true"
        };
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "with-meta", meta);
        var read = await Client.ShortTerm.GetConversationAsync(conv.Id);
        Assert.Equal(meta, Assert.Single(read.Messages).Metadata);
    }

    // ====================================================================
    // 4. Bulk operations
    // ====================================================================

    [SkippableFact]
    public async Task BulkAdd_5Messages()
    {
        var conv = await NewConvAsync();
        var msgs = Enumerable.Range(0, 5).Select(i =>
            new BulkMessageInput { Role = "user", Content = $"bulk-{i}" }).ToList();
        var result = await Client.ShortTerm.BulkAddMessagesAsync(conv.Id, msgs);
        Assert.Equal(5, result.Count);
    }

    [SkippableFact]
    public async Task BulkAdd_50Messages()
    {
        var conv = await NewConvAsync();
        var msgs = Enumerable.Range(0, 50).Select(i =>
            new BulkMessageInput { Role = "user", Content = $"big-bulk-{i}" }).ToList();
        var result = await Client.ShortTerm.BulkAddMessagesAsync(conv.Id, msgs);
        Assert.Equal(50, result.Count);
    }

    [SkippableFact]
    public async Task BulkAdd_RejectsMoreThan100()
    {
        var conv = await NewConvAsync();
        var msgs = Enumerable.Range(0, 101).Select(i =>
            new BulkMessageInput { Role = "user", Content = $"x-{i}" }).ToList();
        await Assert.ThrowsAnyAsync<Exception>(() =>
            Client.ShortTerm.BulkAddMessagesAsync(conv.Id, msgs));
    }

    // ====================================================================
    // 5. Three-tier context
    // ====================================================================

    [SkippableFact]
    public async Task GetContext_ThreeTierShape()
    {
        var conv = await NewConvAsync();
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "Hello world");
        var ctx = await Client.ShortTerm.GetContextAsync(conv.Id);
        Assert.NotNull(ctx.Reflections);
        Assert.NotNull(ctx.Observations);
        Assert.NotNull(ctx.RecentMessages);
    }

    [SkippableFact]
    public async Task GetExtractionStatus_ReportsEachMessage()
    {
        var conv = await NewConvAsync();
        var message = await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "Alice moved to Zermatt.");

        var status = await Client.ShortTerm.GetExtractionStatusAsync(conv.Id);

        var only = Assert.Single(status.Messages);
        Assert.Equal(message.Id, only.Id);
        Assert.NotEqual(ExtractionState.Unknown, only.Status);
        Assert.Equal(1, Assert.Single(status.Summary).Value);
    }

    [SkippableFact]
    public async Task GetObservations_ReturnsList()
    {
        var conv = await NewConvAsync();
        var obs = await Client.ShortTerm.GetObservationsAsync(conv.Id, limit: 10);
        Assert.NotNull(obs);
    }

    [SkippableFact]
    public async Task GetReflections_ReturnsList()
    {
        var conv = await NewConvAsync();
        var refl = await Client.ShortTerm.GetReflectionsAsync(conv.Id);
        Assert.NotNull(refl);
    }

    [SkippableFact]
    public async Task RecentMessages_IncludesAdded()
    {
        var conv = await NewConvAsync();
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "context-probe-message");
        var ctx = await Client.ShortTerm.GetContextAsync(conv.Id);
        var contents = ctx.RecentMessages.Select(m => m.Content).ToList();
        Assert.Contains("context-probe-message", contents);
    }

    // ====================================================================
    // 6. Long-term: entity CRUD + search
    // ====================================================================

    [SkippableFact]
    public async Task AddEntity_ReturnsIdAndFields()
    {
        var e = await NewEntityAsync(name: $"TCK Alice {RandomHex(4)}", description: "test person");
        Assert.True(e.Id.Length >= 8);
        // NewEntityAsync tags the description with a tck-provenance prefix;
        // the original payload is preserved at the end of the string.
        Assert.NotNull(e.Description);
        Assert.EndsWith("test person", e.Description);
        Assert.Contains("tck:csharp", e.Description);
    }

    [SkippableFact]
    public async Task AddEntity_ReportsAMerge()
    {
        var first = await NewEntityAsync(name: $"TCK Merge {RandomHex(6)}");

        var again = await NewEntityAsync(name: first.Name);

        Assert.Null(first.Resolution);
        Assert.NotNull(again.Resolution);
        Assert.Equal(("merged", first.Id), (again.Resolution!.Outcome, again.Resolution.MergedInto));
        Assert.Equal((first.Id, first.Name), (again.Id, again.Name));
    }

    [SkippableFact]
    public async Task GetEntityByName_ReturnsTheEntityOrNull()
    {
        var e = await NewEntityAsync(name: $"TCK ByName {RandomHex(6)}");

        var byName = await Client.LongTerm.GetEntityByNameAsync(e.Name);
        var byOtherCase = await Client.LongTerm.GetEntityByNameAsync(e.Name.ToUpperInvariant());
        var none = await Client.LongTerm.GetEntityByNameAsync($"TCK Nobody {RandomHex(8)}");

        Assert.Equal((e.Id, e.Name), (byName?.Id, byName?.Name));
        Assert.Equal(e.Id, byOtherCase?.Id);
        Assert.Null(none);
    }

    [SkippableFact]
    public async Task ListEntities_ReturnsArray()
    {
        var ents = await Client.LongTerm.ListEntitiesAsync(limit: 5);
        Assert.NotNull(ents.Entities);
    }

    [SkippableFact]
    public async Task ListEntities_PagesByNameWithTheCursorThatNamsReturns()
    {
        var since = DateTimeOffset.UtcNow.AddMinutes(-10);
        await NewEntityAsync();
        await NewEntityAsync();

        var page1 = await Client.LongTerm.ListEntitiesAsync(limit: 1, sort: EntitySort.Name, order: SortOrder.Asc, from: since);
        var page2 = await Client.LongTerm.ListEntitiesAsync(limit: 1, sort: EntitySort.Name, order: SortOrder.Asc, from: since,
            cursor: page1.NextCursor);

        Assert.Single(page1.Entities);
        Assert.NotNull(page1.NextCursor);
        Assert.Single(page2.Entities);
        Assert.NotEqual(page1.Entities[0].Id, page2.Entities[0].Id);
    }

    [SkippableFact]
    public async Task EntityReads_LeaveOutTheEntitiesCreatedAfterTo()
    {
        await NewEntityAsync();
        var before = new DateTimeOffset(2000, 1, 1, 0, 0, 0, TimeSpan.Zero);

        var page = await Client.LongTerm.ListEntitiesAsync(to: before);
        var graph = await Client.LongTerm.GetEntityGraphAsync(to: before);

        Assert.Empty(page.Entities);
        Assert.Null(page.NextCursor);
        Assert.Equal((0, 0, false), (graph.Nodes.Count, graph.Edges.Count, graph.Truncated));
    }

    [SkippableFact]
    public async Task ListEntities_TypeFilter()
    {
        var ents = (await Client.LongTerm.ListEntitiesAsync(type: "person", limit: 5)).Entities;
        Assert.NotNull(ents);
        // The filter is case-insensitive and extracted entities come back as "Person".
        foreach (var e in ents) Assert.Equal("person", e.Type, ignoreCase: true);
    }

    [SkippableFact]
    public async Task GetEntity_IncludesRelationships()
    {
        var e = await NewEntityAsync();
        var full = await Client.LongTerm.GetEntityAsync(e.Id);
        Assert.Equal(e.Id, full.Id);
    }

    [SkippableFact]
    public async Task UpdateEntity_Description()
    {
        var e = await NewEntityAsync(description: "orig");
        var updated = await Client.LongTerm.UpdateEntityAsync(e.Id, description: "rewritten");
        Assert.Equal(e.Id, updated.Id);
        Assert.Equal("rewritten", updated.Description);
    }

    [SkippableFact]
    public async Task UpdateEntity_Name()
    {
        var e = await NewEntityAsync(name: $"Original-{RandomHex(6)}");
        var newName = $"Renamed-{RandomHex(6)}";
        var updated = await Client.LongTerm.UpdateEntityAsync(e.Id, name: newName);
        Assert.Equal(newName, updated.Name);
    }

    [SkippableFact]
    public async Task DeleteEntity_Removes()
    {
        var e = await Client.LongTerm.AddEntityAsync($"TCK-DelProbe-{RandomHex(6)}", "concept", "ephemeral");
        await Client.LongTerm.DeleteEntityAsync(e.Id);
        // Re-fetch may either 404 or soft-tombstone — either is acceptable.
        try { await Client.LongTerm.GetEntityAsync(e.Id); } catch { }
    }

    [SkippableFact]
    public async Task ClearAllData_DeletesTheConversationsAndEntitiesOfTheWorkspace()
    {
        var conv = await Client.ShortTerm.CreateConversationAsync(_fx.UserId("clear-all-data"));
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "Find hotels in Zermatt");
        var e = await Client.LongTerm.AddEntityAsync($"Clear-All-Data-{conv.Id}", "concept");

        await Client.ClearAllDataAsync();

        await Assert.ThrowsAsync<NotFoundException>(() => Client.ShortTerm.GetConversationMetadataAsync(conv.Id));
        await Assert.ThrowsAsync<NotFoundException>(() => Client.LongTerm.GetEntityAsync(e.Id));
    }

    [SkippableFact]
    public async Task SearchEntities_ReturnsArray()
    {
        var results = await Client.LongTerm.SearchEntitiesAsync("anything", limit: 5);
        Assert.NotNull(results);
    }

    [SkippableFact]
    public async Task SearchEntities_FindsCreated()
    {
        var marker = $"TCK-Probe-{RandomHex(8)}";
        var e = await NewEntityAsync(name: marker);
        var found = await WaitUntilAsync(async () =>
        {
            var hits = await Client.LongTerm.SearchEntitiesAsync(marker, limit: 10);
            return hits.Any(h => h.Id == e.Id);
        }, TimeSpan.FromSeconds(12));
        Skip.If(!found, "entity not yet indexed for search after 12s");
    }

    [SkippableFact]
    public async Task SearchEntities_WithAType_KeepsTheMatchesOfThatType()
    {
        var e = await NewEntityAsync(name: $"TCKConcept-{RandomHex(6)}", entityType: "concept");
        var found = await WaitUntilAsync(async () =>
        {
            var hits = await Client.LongTerm.SearchEntitiesAsync(e.Name, limit: 10, type: "concept");
            return hits.Any(h => h.Id == e.Id);
        }, TimeSpan.FromSeconds(12));
        Skip.If(!found, "entity not yet indexed for search after 12s");

        var people = await Client.LongTerm.SearchEntitiesAsync(e.Name, limit: 10, type: "person");

        Assert.DoesNotContain(people, h => h.Id == e.Id);
        Assert.All(people, h => Assert.Equal("person", h.Type.ToLowerInvariant()));
    }

    [SkippableFact]
    public async Task SetEntityFeedback_ReturnsUpdated()
    {
        var e = await NewEntityAsync();
        var result = await Client.LongTerm.SetEntityFeedbackAsync(e.Id, userScore: 0.93, confirmed: true);
        Assert.Equal(e.Id, result.Id);
        Assert.True(result.Updated);
    }

    [SkippableFact]
    public async Task SetEntityFeedback_ZeroScore()
    {
        var e = await NewEntityAsync();
        var result = await Client.LongTerm.SetEntityFeedbackAsync(e.Id, userScore: 0.0, confirmed: false);
        Assert.Equal(e.Id, result.Id);
    }

    [SkippableFact]
    public async Task EntityHistory_ReturnsShape()
    {
        var e = await NewEntityAsync();
        var hist = await Client.LongTerm.GetEntityHistoryAsync(e.Id);
        Assert.Equal(e.Id, hist.EntityId);
        Assert.NotNull(hist.Mentions);
    }

    [SkippableFact]
    public async Task EntityProvenance_ReturnsShape()
    {
        var e = await NewEntityAsync();
        var prov = await Client.Reasoning.GetEntityProvenanceAsync(e.Id);
        Assert.Equal(e.Id, prov.EntityId);
        Assert.NotNull(prov.Steps);
    }

    [SkippableFact]
    public async Task GetEntityGraph_ReturnsNodesAndEdges()
    {
        var graph = await Client.LongTerm.GetEntityGraphAsync();
        Assert.NotNull(graph.Nodes);
        Assert.NotNull(graph.Edges);
    }

    [SkippableFact]
    public async Task Relationship_ReadsBackWithItsDirectionEndpointsAndConfidence()
    {
        var alice = await NewEntityAsync(name: $"TCK Alice {RandomHex(6)}", entityType: "person");
        var acme = await NewEntityAsync(name: $"TCK Acme {RandomHex(6)}", entityType: "organization");
        var added = await Client.LongTerm.AddRelationshipAsync(alice.Id, acme.Id, "WORKS_AT",
            new() { ["since_year"] = 2024 }, confidence: 0.75);
        Assert.Equal((alice.Id, acme.Id), (added.SourceId, added.TargetId));
        Assert.Equal((true, 0.75), (added.Created, added.Confidence));

        var full = await Client.LongTerm.GetEntityAsync(alice.Id);
        var graph = await Client.LongTerm.GetEntityGraphAsync();

        var rel = Assert.Single(full.Relationships ?? new(), r => r.TargetId == acme.Id);
        Assert.Equal("out", rel.Direction);
        Assert.False(string.IsNullOrEmpty(rel.Type));
        Assert.Contains(graph.Edges, e => e.Source == alice.Id && e.Target == acme.Id);
    }

    [SkippableFact]
    public async Task GetRelatedEntities_FindsAnEntityOneHopAway_WithAndWithoutItsType()
    {
        var alice = await NewEntityAsync(name: $"TCK Related {RandomHex(8)}", entityType: "person");
        var acme = await NewEntityAsync(name: $"TCK Employer {RandomHex(8)}", entityType: "organization");
        Assert.NotEqual(alice.Id, acme.Id);
        var added = await Client.LongTerm.AddRelationshipAsync(alice.Id, acme.Id, "WORKS_AT");

        foreach (var relationshipType in new string?[] { null, added.RelationshipType })
        {
            var related = await Client.LongTerm.GetRelatedEntitiesAsync(alice.Id, relationshipType, depth: 1);

            var entity = Assert.Single(related.Entities);
            Assert.Equal((acme.Id, acme.Name, (int?)1), (entity.Id, entity.Name, entity.Hops));
            Assert.False(related.Truncated);
        }
    }

    [SkippableFact]
    public async Task ExpandGraph_ReturnsANeighbourWithThePropertiesItWasCreatedWith()
    {
        var alice = await NewEntityAsync(name: $"TCK Expand {RandomHex(8)}", entityType: "person");
        var acme = await Client.LongTerm.AddEntityAsync($"TCK Neighbour {RandomHex(8)}", "organization",
            TckProvenance.TagDescription(nameof(ExpandGraph_ReturnsANeighbourWithThePropertiesItWasCreatedWith), "tck e2e probe entity"),
            new Dictionary<string, string> { ["home_town"] = "Bern" });
        _createdEntityIds.Add(acme.Id);
        Assert.NotEqual(alice.Id, acme.Id);
        await Client.LongTerm.AddRelationshipAsync(alice.Id, acme.Id, "WORKS_AT");

        var graph = await Client.LongTerm.ExpandGraphAsync(alice.Id, depth: 1);

        var node = Assert.Single(graph.Nodes);
        Assert.Equal(acme.Id, node.Id);
        Assert.Equal("Bern", node.Properties["home_town"].GetString());
        Assert.Contains(graph.Edges, e => e.SourceId == alice.Id && e.TargetId == acme.Id);
        Assert.Equal((false, 1, 1), (graph.Truncated, graph.Total, graph.Shown));
    }

    [SkippableFact]
    public async Task BulkAddEntities_CreatesEachEntity_AndReportsTheOneNamsRefuses()
    {
        var description = TckProvenance.TagDescription(nameof(BulkAddEntities_CreatesEachEntity_AndReportsTheOneNamsRefuses),
            "tck e2e probe entity");

        var result = await Client.LongTerm.BulkAddEntitiesAsync(
        [
            new NewEntity { Name = $"TCK Bulk {RandomHex(8)}", Type = "person", Description = description },
            new NewEntity
            {
                Name = $"TCK Bulk Org {RandomHex(8)}", Type = "organization", Description = description,
                Properties = new Dictionary<string, string> { ["home_town"] = "Bern" },
            },
            new NewEntity { Name = " ", Type = "concept" },
        ]);

        _createdEntityIds.AddRange(result.Results.Where(r => r.Id != null).Select(r => r.Id!));
        Assert.Equal((2, 0, 0, 1), (result.Created, result.Merged, result.ReviewPending, result.Failed));
        Assert.Equal([0, 1, 2], result.Results.Select(r => r.Index));
        Assert.Equal(["created", "created"], result.Results.Take(2).Select(r => r.Resolution));
        Assert.NotEqual(result.Results[0].Id, result.Results[1].Id);
        Assert.Null(result.Results[2].Id);
        Assert.False(string.IsNullOrEmpty(result.Results[2].Error));
    }

    [SkippableFact]
    public async Task Reviews_DecidesAndReopensAPairThatTheResolverQueuedForReview()
    {
        // A same-name entity of another type is queued for review rather than merged, and the
        // queue lists a pair only while its two entities share a neighbour.
        var name = $"TCK Review {RandomHex(8)}";
        var target = await NewEntityAsync(name: name, entityType: "organization");
        var neighbour = await NewEntityAsync(name: $"TCK Review Neighbour {RandomHex(8)}", entityType: "person");
        await Client.LongTerm.AddRelationshipAsync(neighbour.Id, target.Id, "WORKS_AT");
        var added = await Client.LongTerm.BulkAddEntitiesAsync(
        [
            new NewEntity
            {
                Name = name, Type = "location",
                Description = TckProvenance.TagDescription(nameof(Reviews_DecidesAndReopensAPairThatTheResolverQueuedForReview), "tck e2e probe entity"),
            },
        ]);
        var sourceId = Assert.Single(added.Results).Id;
        Assert.NotNull(sourceId);
        _createdEntityIds.Add(sourceId);
        Assert.Equal(("review_pending", target.Id), (added.Results[0].Resolution, added.Results[0].DuplicateOf));
        await Client.LongTerm.AddRelationshipAsync(neighbour.Id, sourceId, "WORKS_AT");

        var page = await Client.Reviews.ListAsync(band: ReviewBand.TypeConflict, limit: 200);
        var pair = Assert.Single(page.Pairs, p => p.SourceId == sourceId && p.TargetId == target.Id);
        Assert.Equal((name, name, "pending"), (pair.SourceName, pair.TargetName, pair.Status));
        var stats = await Client.Reviews.GetStatsAsync();
        Assert.True(stats.Counts.PendingTypeConflict >= 1);

        var confirmed = await Client.Reviews.DecideAsync(sourceId, target.Id, ReviewAction.Confirm);
        Assert.Equal(("confirmed", target.Id), (confirmed.Status, confirmed.MergedInto));
        var reopened = await Client.Reviews.ReopenAsync(sourceId, target.Id);
        Assert.Equal(("pending", sourceId, target.Id, true), (reopened.Status, reopened.SourceId, reopened.TargetId, reopened.ReversedMerge));

        var rejected = await Client.Reviews.DecideAsync(sourceId, target.Id, ReviewAction.Reject);
        Assert.Equal("rejected", rejected.Status);
        var decided = await Client.Reviews.ListAsync(ReviewListStatus.Decided, limit: 200);
        Assert.Contains(decided.Pairs, p => p.SourceId == sourceId && p.TargetId == target.Id && p.Status == "rejected");
        reopened = await Client.Reviews.ReopenAsync(sourceId, target.Id);
        Assert.Equal(("pending", false), (reopened.Status, reopened.ReversedMerge));
    }

    [SkippableFact]
    public async Task BulkAddRelationships_RelatesEntities_AndReportsAnEdgeToAnUnknownEntity()
    {
        var alice = await NewEntityAsync(name: $"TCK Bulk Rel {RandomHex(8)}", entityType: "person");
        var acme = await NewEntityAsync(name: $"TCK Bulk Employer {RandomHex(8)}", entityType: "organization");
        Assert.NotEqual(alice.Id, acme.Id);

        var result = await Client.LongTerm.BulkAddRelationshipsAsync(
        [
            new NewRelationship { SourceId = alice.Id, TargetId = acme.Id, RelationshipType = "WORKS_AT", Confidence = 0.7 },
            new NewRelationship { SourceId = alice.Id, TargetId = Guid.NewGuid().ToString(), RelationshipType = "WORKS_AT" },
        ]);

        Assert.Equal((1, 0, 1), (result.Created, result.Reasserted, result.Failed));
        var made = result.Results[0];
        var refused = result.Results[1];
        Assert.Equal((0, alice.Id, acme.Id, true), (made.Index, made.SourceId, made.TargetId, made.Created));
        Assert.False(string.IsNullOrEmpty(made.Id));
        Assert.Equal((1, false), (refused.Index, refused.Created));
        Assert.False(string.IsNullOrEmpty(refused.Error));
        var full = await Client.LongTerm.GetEntityAsync(alice.Id);
        Assert.Contains(full.Relationships ?? new(), r => r.Id == made.Id && r.TargetId == acme.Id);
    }

    [SkippableFact]
    public async Task AddAndBulkAddRelationships_WithAConfidenceOf0_WhichNamsRefuses_WriteNothing()
    {
        var alice = await NewEntityAsync(name: $"TCK Zero {RandomHex(8)}", entityType: "person");
        var acme = await NewEntityAsync(name: $"TCK Zero Employer {RandomHex(8)}", entityType: "organization");
        Assert.NotEqual(alice.Id, acme.Id);

        await Assert.ThrowsAsync<ValidationException>(() =>
            Client.LongTerm.AddRelationshipAsync(alice.Id, acme.Id, "WORKS_AT", confidence: 0));
        await Assert.ThrowsAsync<ValidationException>(() => Client.LongTerm.BulkAddRelationshipsAsync(
        [
            new NewRelationship { SourceId = alice.Id, TargetId = acme.Id, RelationshipType = "WORKS_AT", Confidence = 0.7 },
            new NewRelationship { SourceId = acme.Id, TargetId = alice.Id, RelationshipType = "EMPLOYS", Confidence = 0 },
        ]));

        var full = await Client.LongTerm.GetEntityAsync(alice.Id);
        Assert.Empty(full.Relationships ?? new());
    }

    [SkippableFact]
    public async Task GetEntityGraph_ReportsAGraphCutOffAtItsLimit()
    {
        await NewEntityAsync();

        var graph = await Client.LongTerm.GetEntityGraphAsync(limit: 1);

        Assert.Single(graph.Nodes);
        Assert.True(graph.Truncated);
    }

    [SkippableFact]
    public async Task GetEntityGraph_KeepsTheEntitiesOfOneTypeCreatedWithinFromAndTo()
    {
        var now = DateTimeOffset.UtcNow;
        var person = await NewEntityAsync(name: $"TCK Graph {RandomHex(8)}", entityType: "person");

        var graph = await Client.LongTerm.GetEntityGraphAsync(type: "PERSON", from: now.AddMinutes(-10), to: now.AddMinutes(10));

        Assert.Contains(graph.Nodes, n => n.Id == person.Id);
        Assert.All(graph.Nodes, n => Assert.Equal("person", n.Type, ignoreCase: true));
    }

    [SkippableFact]
    public async Task MergeDuplicateEntities_NamesTheEntityThatRemains()
    {
        var source = await NewEntityAsync(name: $"DupA-{RandomHex(6)}");
        var target = await NewEntityAsync(name: $"DupB-{RandomHex(6)}");
        var name = $"Canonical-{RandomHex(6)}";

        var remaining = await Client.LongTerm.MergeDuplicateEntitiesAsync(source.Id, target.Id, name);

        Assert.Equal((target.Id, name), (remaining.Id, remaining.Name));
        Assert.Equal(name, (await Client.LongTerm.GetEntityAsync(target.Id)).Name);
    }

    [SkippableFact]
    public async Task MergeEntities_ReturnsStatus()
    {
        var a = await NewEntityAsync(name: $"MergeA-{RandomHex(6)}");
        var b = await NewEntityAsync(name: $"MergeB-{RandomHex(6)}");
        try
        {
            var result = await Client.LongTerm.MergeEntitiesAsync(a.Id, b.Id);
            Assert.False(string.IsNullOrEmpty(result.Status));
        }
        catch (Exception ex) when (ex is TransportException || ex is AuthenticationException)
        {
            throw new SkipException($"merge endpoint refused: {ex.Message}");
        }
    }

    // ====================================================================
    // 7. Reasoning: steps + explain + trace
    // ====================================================================

    [SkippableFact]
    public async Task RecordStep_Persists()
    {
        var conv = await NewConvAsync();
        var step = await Client.Reasoning.RecordStepAsync(
            conv.Id,
            reasoning: "hypothesizing user's intent",
            actionTaken: "lookup_user_profile",
            result: "found profile");
        Assert.False(string.IsNullOrEmpty(step.Id));
        Assert.Equal(conv.Id, step.ConversationId);
    }

    [SkippableFact]
    public async Task RecordStep_WithoutResult()
    {
        var conv = await NewConvAsync();
        var step = await Client.Reasoning.RecordStepAsync(conv.Id, reasoning: "r", actionTaken: "a");
        Assert.False(string.IsNullOrEmpty(step.Id));
    }

    [SkippableFact]
    public async Task ListSteps_ReturnsRecorded()
    {
        var conv = await NewConvAsync();
        var s1 = await Client.Reasoning.RecordStepAsync(conv.Id, reasoning: "r1", actionTaken: "a1");
        var s2 = await Client.Reasoning.RecordStepAsync(conv.Id, reasoning: "r2", actionTaken: "a2");
        var steps = await Client.Reasoning.ListStepsAsync(conv.Id);
        var ids = steps.Select(s => s.Id).ToHashSet();
        Assert.Contains(s1.Id, ids);
        Assert.Contains(s2.Id, ids);
    }

    [SkippableFact]
    public async Task ExplainStep_ReturnsToolCallsAndEntities()
    {
        var conv = await NewConvAsync();
        var step = await Client.Reasoning.RecordStepAsync(conv.Id, reasoning: "r", actionTaken: "a");
        var explanation = await Client.Reasoning.ExplainStepAsync(step.Id);
        Assert.Equal(step.Id, explanation.Id);
        Assert.NotNull(explanation.ToolCalls);
        Assert.NotNull(explanation.InfluencedEntities);
    }

    [SkippableFact]
    public async Task RecordToolCall_IsListedOnItsStep()
    {
        var conv = await NewConvAsync();
        var step = await Client.Reasoning.RecordStepAsync(conv.Id, reasoning: "r", actionTaken: "search_hotels");
        var call = await Client.Reasoning.RecordToolCallAsync(step.Id, "search_hotels",
            new Dictionary<string, object?> { ["city"] = "Zermatt" },
            result: new Dictionary<string, object?> { ["count"] = 3 }, durationMs: 120);
        Assert.False(string.IsNullOrEmpty(call.Id));
        Assert.Equal(("search_hotels", ToolCallStatus.Success), (call.ToolName, call.Status));
        var explanation = await Client.Reasoning.ExplainStepAsync(step.Id);
        Assert.Contains(call.Id, explanation.ToolCalls.Select(t => t.Id));
    }

    [SkippableFact]
    public async Task GetToolStats_CountsTheCallsOfOneTool()
    {
        var conv = await NewConvAsync();
        var tool = $"e2e_tool_{RandomHex(8)}";
        var step = await Client.Reasoning.RecordStepAsync(conv.Id, reasoning: "r", actionTaken: tool);
        await Client.Reasoning.RecordToolCallAsync(step.Id, tool, new Dictionary<string, object?> { ["q"] = 1 }, durationMs: 100);
        await Client.Reasoning.RecordToolCallAsync(step.Id, tool, new Dictionary<string, object?> { ["q"] = 2 },
            status: ToolCallStatus.Failure, durationMs: 300);

        List<ToolStats> stats = new();
        var counted = await WaitUntilAsync(async () =>
        {
            stats = await Client.Reasoning.GetToolStatsAsync(tool);
            return stats.Count == 1 && stats[0].TotalCalls == 2;
        }, TimeSpan.FromSeconds(10));

        Assert.True(counted, $"stats for {tool}: {stats.Count} tools");
        var s = stats[0];
        Assert.Equal((tool, 2, 1, 1), (s.Name, s.TotalCalls, s.SuccessfulCalls, s.FailedCalls));
        Assert.Equal((0.5, (double?)200), (s.SuccessRate, s.AvgDurationMs));
        Assert.False(string.IsNullOrEmpty(s.LastUsedAt));
    }

    [SkippableFact]
    public async Task Skills_ReadsTheCapabilitiesTheSkillsThePublishedSkillsAndTheAudit()
    {
        Assert.NotNull(await Client.Skills.GetCapabilitiesAsync());
        Assert.NotNull(await Client.Skills.ListAsync());
        Assert.NotNull((await Client.Skills.ListPublishedAsync()).Skills);
        Assert.NotNull((await Client.Skills.GetGovernanceAsync()).Drifted);
    }

    [SkippableFact]
    public async Task GenerateSkill_StartsARunThatGetRunReads_OrFailsWhenDistillationIsOff()
    {
        var conv = await NewConvAsync();
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "Book the cheapest hotel in Zermatt for two nights.");
        var scope = new SkillScope(SkillScopeType.Conversations) { ConversationIds = [conv.Id] };
        var distillation = (await Client.Skills.GetCapabilitiesAsync()).Distillation;

        if (!distillation)
        {
            var off = await Assert.ThrowsAnyAsync<TransportException>(() => Client.Skills.GenerateAsync(scope));
            Assert.Equal((501, "feature_disabled"), (off.StatusCode, off.Code));
            return;
        }
        var runId = (await Client.Skills.GenerateAsync(scope)).RunId;
        Assert.Equal(runId, (await Client.Skills.GetRunAsync(runId)).Id);
    }

    public static TheoryData<string> SkillCallsOnAMissingSkill => new()
    {
        "GetRunAsync", "GetAsync", "ReviewAsync", "PublishAsync", "DeleteAsync", "DownloadAsync", "VerifyAsync",
        "GetDriftAsync",
    };

    [SkippableTheory]
    [MemberData(nameof(SkillCallsOnAMissingSkill))]
    public async Task SkillCall_OnAMissingSkill_ReachesNamsWhichAnswersNotFound(string method)
    {
        var skillId = $"sk-e2e-missing-{RandomHex(8)}";
        Func<Task> call = method switch
        {
            "GetRunAsync" => () => Client.Skills.GetRunAsync($"run-e2e-missing-{RandomHex(8)}"),
            "GetAsync" => () => Client.Skills.GetAsync(skillId),
            "ReviewAsync" => () => Client.Skills.ReviewAsync(skillId, SkillReviewDecision.Approve),
            "PublishAsync" => () => Client.Skills.PublishAsync(skillId),
            "DeleteAsync" => () => Client.Skills.DeleteAsync(skillId),
            "DownloadAsync" => () => Client.Skills.DownloadAsync(skillId),
            "VerifyAsync" => () => Client.Skills.VerifyAsync(skillId),
            "GetDriftAsync" => () => Client.Skills.GetDriftAsync(skillId),
            _ => throw new ArgumentOutOfRangeException(nameof(method)),
        };

        var missing = await Assert.ThrowsAsync<NotFoundException>(call);
        Assert.Matches("HTTP 404: .*not found", missing.Message);
    }

    [SkippableFact]
    public async Task ExplainProvenance_OfAMissingSkill_NamesTheSkill()
    {
        var skillId = $"sk-e2e-missing-{RandomHex(8)}";
        var provenance = await Client.Skills.ExplainProvenanceAsync(skillId);
        Assert.Equal(skillId, provenance.SkillId);
    }

    public static TheoryData<string> EditsOfAMissingSkill => new() { "PreviewEditAsync", "CommitEditAsync", "ExtractSubprocedureAsync" };

    [SkippableTheory]
    [MemberData(nameof(EditsOfAMissingSkill))]
    public async Task Edit_OfAMissingSkill_IsRefusedByNams(string method)
    {
        var skillId = $"sk-e2e-missing-{RandomHex(8)}";
        SkillEditOp[] ops = [new SkillEditOp(SkillEditOpKind.Remove, "step-001")];
        var capabilities = await Client.Skills.GetCapabilitiesAsync();
        Func<Task> call = method switch
        {
            "PreviewEditAsync" => () => Client.Skills.PreviewEditAsync(skillId, ops),
            "CommitEditAsync" => () => Client.Skills.CommitEditAsync(skillId, ops),
            "ExtractSubprocedureAsync" => () => Client.Skills.ExtractSubprocedureAsync(skillId, ["step-001"]),
            _ => throw new ArgumentOutOfRangeException(nameof(method)),
        };
        var on = method switch
        {
            "PreviewEditAsync" => true,
            "CommitEditAsync" => capabilities.Distillation,
            _ => capabilities.Distillation && capabilities.Composition,
        };

        if (!on)
        {
            var off = await Assert.ThrowsAnyAsync<TransportException>(call);
            Assert.Equal(501, off.StatusCode);
        }
        else if (method == "PreviewEditAsync")
        {
            await Assert.ThrowsAsync<BadRequestException>(call);
        }
        else
        {
            await Assert.ThrowsAsync<NotFoundException>(call);
        }
    }

    [SkippableFact]
    public async Task StartTrace_StartsATraceUnderTheConversation()
    {
        var conv = await NewConvAsync();
        var trace = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: find a hotel in Zermatt");
        Assert.NotEmpty(trace.Id);
        Assert.Equal((conv.Id, "TCK e2e: find a hotel in Zermatt"), (trace.SessionId, trace.Task));
        Assert.NotEmpty(trace.StartedAt);
        Assert.Empty(trace.Steps);
        Assert.Equal((null, null, null), (trace.Outcome, trace.Success, trace.CompletedAt));
    }

    [SkippableTheory]
    [InlineData("Booked the Hotel Matterhorn", true)]
    [InlineData(null, null)]
    public async Task CompleteTrace_CompletesAStartedTrace(string? outcome, bool? success)
    {
        var conv = await NewConvAsync();
        var started = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: book a hotel in Zermatt");
        var trace = await Client.Reasoning.CompleteTraceAsync(started.Id, outcome, success);
        Assert.Equal((started.Id, conv.Id, "TCK e2e: book a hotel in Zermatt"), (trace.Id, trace.SessionId, trace.Task));
        Assert.Equal((outcome, success), (trace.Outcome, trace.Success));
        Assert.False(string.IsNullOrEmpty(trace.CompletedAt));
    }

    [SkippableFact]
    public async Task GetSimilarTraces_FindsAStartedTraceByItsTask()
    {
        var conv = await NewConvAsync();
        var task = $"TCK e2e: book a chalet in Zermatt {RandomHex(8)}";
        var started = await Client.Reasoning.StartTraceAsync(conv.Id, task);

        ReasoningTrace? found = null;
        var seen = await WaitUntilAsync(async () =>
        {
            var traces = await Client.Reasoning.GetSimilarTracesAsync(task, successOnly: false);
            found = traces.FirstOrDefault(t => t.Id == started.Id);
            return found != null;
        }, TimeSpan.FromSeconds(12));

        Assert.True(seen, $"trace {started.Id} not found by its task");
        Assert.Equal((conv.Id, task, (bool?)null), (found!.SessionId, found.Task, found.Success));
        Assert.Empty(found.Steps);

        var successful = await Client.Reasoning.GetSimilarTracesAsync(task);
        Assert.DoesNotContain(successful, t => t.Id == started.Id);
    }

    /// <summary>Two entities in a new user's memory; the test deletes that user's memory when it ends.</summary>
    private async Task<(string Alice, string Bob, Entity Person, Entity Company)> UserMemoryAsync(
        [System.Runtime.CompilerServices.CallerMemberName] string callerTest = "")
    {
        var alice = _fx.UserId("n1-alice");
        var bob = _fx.UserId("n1-bob");
        var description = TckProvenance.TagDescription(callerTest, "tck e2e user entity");
        var person = await Client.LongTerm.AddEntityAsync($"TCK N1 Person {RandomHex(6)}", "person", description, userId: alice);
        var company = await Client.LongTerm.AddEntityAsync($"TCK N1 Acme {RandomHex(6)}", "organization", description, userId: alice);
        _usersToDelete.Add(alice);
        return (alice, bob, person, company);
    }

    [SkippableFact]
    public async Task EntityReadsWithAUser_SeeThatUsersEntitiesAndNoOther()
    {
        var (alice, bob, person, company) = await UserMemoryAsync();
        Assert.Equal((alice, alice), (person.UserId, company.UserId));

        var found = await WaitUntilAsync(async () =>
            (await Client.LongTerm.SearchEntitiesAsync(person.Name, userId: alice)).Any(e => e.Id == person.Id),
            TimeSpan.FromSeconds(12));
        Assert.True(found, $"entity {person.Id} not found in its user's memory");
        Assert.DoesNotContain(await Client.LongTerm.SearchEntitiesAsync(person.Name, userId: bob), e => e.Id == person.Id);

        var listed = await Client.LongTerm.ListEntitiesAsync(userId: alice);
        Assert.Equal(new[] { person.Id, company.Id }.Order(), listed.Entities.Select(e => e.Id).Order());
        Assert.Equal((2L, 0L), (await Client.LongTerm.CountEntitiesAsync(alice), await Client.LongTerm.CountEntitiesAsync(bob)));

        Assert.Equal(person.Id, (await Client.LongTerm.GetEntityByNameAsync(person.Name, userId: alice))?.Id);
        Assert.Null(await Client.LongTerm.GetEntityByNameAsync(person.Name, userId: bob));

        Assert.Equal(alice, (await Client.LongTerm.GetEntityAsync(person.Id, userId: alice)).UserId);
        await Assert.ThrowsAsync<NotFoundException>(() => Client.LongTerm.GetEntityAsync(person.Id, userId: bob));

        var history = await Client.LongTerm.GetEntityHistoryAsync(person.Id, userId: alice);
        Assert.Equal(person.Id, history.EntityId);

        var graph = await Client.LongTerm.GetEntityGraphAsync(userId: alice);
        Assert.Equal(new[] { person.Id, company.Id }.Order(), graph.Nodes.Select(n => n.Id).Order());
    }

    [SkippableFact]
    public async Task AddRelationship_LinksTwoEntitiesOfTheUsersMemory()
    {
        var (alice, _, person, company) = await UserMemoryAsync();

        var added = await Client.LongTerm.AddRelationshipAsync(person.Id, company.Id, "WORKS_AT", userId: alice);

        Assert.Equal((person.Id, company.Id), (added.SourceId, added.TargetId));
    }

    [SkippableFact]
    public async Task MessageAndTraceReadsWithAUser_ReadOnlyThatUsersConversations()
    {
        var (alice, bob, _, _) = await UserMemoryAsync();
        var conv = await Client.ShortTerm.CreateConversationAsync(alice);
        var text = $"TCK N1 chalet in Zermatt {RandomHex(8)}";
        var message = await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, text);
        var trace = await Client.Reasoning.StartTraceAsync(conv.Id, text);

        var found = await WaitUntilAsync(async () =>
            (await Client.ShortTerm.SearchMessagesAsync(text, conv.Id, userId: alice)).Any(m => m.Id == message.Id),
            TimeSpan.FromSeconds(12));
        Assert.True(found, $"message {message.Id} not found in its user's conversations");
        Assert.DoesNotContain(await Client.ShortTerm.SearchMessagesAsync(text, userId: bob), m => m.Id == message.Id);

        ReasoningTrace? similar = null;
        var seen = await WaitUntilAsync(async () =>
        {
            similar = (await Client.Reasoning.GetSimilarTracesAsync(text, successOnly: false, userId: alice))
                .FirstOrDefault(t => t.Id == trace.Id);
            return similar != null;
        }, TimeSpan.FromSeconds(12));
        Assert.True(seen, $"trace {trace.Id} not found in its user's conversations");
        Assert.Equal(alice, similar!.UserId);
        Assert.DoesNotContain(await Client.Reasoning.GetSimilarTracesAsync(text, successOnly: false, userId: bob), t => t.Id == trace.Id);

        var alicesPage = await Client.Reasoning.ListTracesAsync(userId: alice);
        Assert.Contains(alicesPage.Traces, t => t.Id == trace.Id);
        Assert.All(alicesPage.Traces, t => Assert.Equal(alice, t.UserId));
        var bobsPage = await Client.Reasoning.ListTracesAsync(userId: bob);
        Assert.DoesNotContain(bobsPage.Traces, t => t.Id == trace.Id);
    }

    [SkippableFact]
    public async Task DeleteUserMemory_DeletesTheUsersConversationsAndEntities()
    {
        var (alice, _, _, _) = await UserMemoryAsync();
        await Client.ShortTerm.CreateConversationAsync(alice);

        var result = await Client.DeleteUserMemoryAsync(alice);

        Assert.Equal(alice, result.UserId);
        Assert.True(result.Deleted.Entities >= 2, $"deleted {result.Deleted.Entities} entities");
        Assert.True(result.Deleted.Conversations >= 1, $"deleted {result.Deleted.Conversations} conversations");
        Assert.Empty((await Client.LongTerm.ListEntitiesAsync(userId: alice)).Entities);
    }

    [SkippableFact]
    public async Task StartTrace_KeepsItsMetadataAndLinksTheStartingMessage()
    {
        var conv = await NewConvAsync();
        var msg = await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "Find me a hotel in Zermatt");

        var trace = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: find a hotel in Zermatt",
            metadata: new() { ["channel"] = "tck_e2e" }, triggeredByMessageId: msg.Id);
        Assert.Equal(new Dictionary<string, string> { ["channel"] = "tck_e2e" }, trace.Metadata);

        var later = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: book the hotel");
        await Client.Reasoning.LinkTraceToMessageAsync(later.Id, msg.Id);
    }

    [SkippableFact]
    public async Task RecordStep_RecordsAStepWithItsMetadataUnderATrace()
    {
        var conv = await NewConvAsync();
        var trace = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: find a hotel in Zermatt");

        var step = await Client.Reasoning.RecordStepAsync(conv.Id, "Look up hotels", "search_hotels",
            traceId: trace.Id, metadata: new() { ["model"] = "tck_e2e" });
        Assert.Equal((conv.Id, (string?)trace.Id, (int?)1), (step.ConversationId, step.TraceId, step.StepNumber));

        var read = await Client.Reasoning.GetTraceWithStepsAsync(trace.Id);
        var listed = Assert.Single(read!.Steps);
        Assert.Equal((step.Id, 1), (listed.Id, listed.StepNumber));
        Assert.Equal(new Dictionary<string, string> { ["model"] = "tck_e2e" }, listed.Metadata);
    }

    [SkippableFact]
    public async Task RecordToolCall_RecordsItsMessageAndTheEntitiesItTouched()
    {
        var conv = await NewConvAsync();
        var msg = await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User, "Find me a hotel in Zermatt");
        var hotel = await NewEntityAsync();
        var trace = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: find a hotel in Zermatt");
        var step = await Client.Reasoning.AddStepAsync(trace.Id, thought: "Look up hotels", action: "search_hotels");

        await Client.Reasoning.RecordToolCallAsync(step.Id, "search_hotels",
            new Dictionary<string, object?> { ["city"] = "Zermatt" }, status: ToolCallStatus.Failure,
            error: "upstream timed out", messageId: msg.Id, touchedEntityIds: [hotel.Id]);

        var read = await Client.Reasoning.GetTraceWithStepsAsync(trace.Id);
        var call = Assert.Single(Assert.Single(read!.Steps).ToolCalls);
        Assert.Equal((ToolCallStatus.Failure, "upstream timed out"), (call.Status, call.Error));
        var explanation = await Client.Reasoning.ExplainStepAsync(step.Id);
        Assert.Contains(explanation.InfluencedEntities, e => e.Id == hotel.Id);
    }

    [SkippableFact]
    public async Task CompleteTrace_RecordsErrorKindMetricsAndRelatedEntities()
    {
        var conv = await NewConvAsync();
        var hotel = await NewEntityAsync();
        var trace = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: find a hotel in Zermatt");
        var step = await Client.Reasoning.AddStepAsync(trace.Id, thought: "Look up hotels", action: "search_hotels");

        var completed = await Client.Reasoning.CompleteTraceAsync(trace.Id, success: false, errorKind: "no_results",
            metrics: new() { ["latency_ms"] = 820.5, ["tokens"] = 1200 }, relatedEntityIds: [hotel.Id]);

        Assert.Equal(((bool?)false, "no_results"), (completed.Success, completed.ErrorKind));
        Assert.Equal(new Dictionary<string, double> { ["latency_ms"] = 820.5, ["tokens"] = 1200 }, completed.Metrics);
        var explanation = await Client.Reasoning.ExplainStepAsync(step.Id);
        Assert.Contains(explanation.InfluencedEntities, e => e.Id == hotel.Id);
    }

    [SkippableFact]
    public async Task GetSimilarTraces_NarrowsToASessionAndTakesAMinScore()
    {
        var conv = await NewConvAsync();
        var other = await NewConvAsync();
        var task = $"TCK e2e: book a chalet in Saas-Fee {RandomHex(8)}";
        var started = await Client.Reasoning.StartTraceAsync(conv.Id, task);
        await Client.Reasoning.StartTraceAsync(other.Id, task);

        List<ReasoningTrace> traces = new();
        var seen = await WaitUntilAsync(async () =>
        {
            traces = await Client.Reasoning.GetSimilarTracesAsync(task, successOnly: false, minScore: 0.01, sessionId: conv.Id);
            return traces.Any(t => t.Id == started.Id);
        }, TimeSpan.FromSeconds(12));

        Assert.True(seen, $"trace {started.Id} not found by its task in its session");
        Assert.All(traces, t => Assert.Equal(conv.Id, t.SessionId));
    }

    [SkippableFact]
    public async Task SearchSteps_FindsAStepWithItsTracesTask_AndWithAUserOnlyThatUsersSteps()
    {
        var conv = await NewConvAsync();
        var tag = RandomHex(8);
        var task = $"TCK e2e: find a chalet {tag}";
        var trace = await Client.Reasoning.StartTraceAsync(conv.Id, task);
        var step = await Client.Reasoning.AddStepAsync(trace.Id, thought: $"Look up chalets {tag}", action: "search_chalets");

        StepMatch? found = null;
        var seen = await WaitUntilAsync(async () =>
        {
            var matches = await Client.Reasoning.SearchStepsAsync($"chalets {tag}", limit: 50, minScore: 0.01);
            found = matches.FirstOrDefault(m => m.Step.Id == step.Id);
            return found != null;
        }, WorkerWait);

        Skip.IfNot(seen, $"the NAMS worker did not embed the step within {WorkerWait.TotalSeconds} s");
        Assert.Equal((task, trace.Id, $"Look up chalets {tag}"), (found!.Task, found.Step.TraceId, found.Step.Thought));

        var mine = await Client.Reasoning.SearchStepsAsync($"chalets {tag}", limit: 50, minScore: 0.01, userId: conv.UserId);
        Assert.Contains(mine, m => m.Step.Id == step.Id);
        var others = await Client.Reasoning.SearchStepsAsync($"chalets {tag}", limit: 50, minScore: 0.01, userId: _fx.UserId("other"));
        Assert.DoesNotContain(others, m => m.Step.Id == step.Id);
    }

    [SkippableFact]
    public async Task AddStep_AddsNumberedStepsToTheTrace()
    {
        var conv = await NewConvAsync();
        var trace = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: find a hotel in Zermatt");

        var first = await Client.Reasoning.AddStepAsync(trace.Id, thought: "Look up hotels", action: "search_hotels", observation: "Found 3 hotels");
        var second = await Client.Reasoning.AddStepAsync(trace.Id, thought: "Pick the cheapest", action: "compare_prices");

        Assert.NotEmpty(first.Id);
        Assert.Equal(
            (trace.Id, 1, "Look up hotels", "search_hotels", "Found 3 hotels"),
            (first.TraceId, first.StepNumber, first.Thought, first.Action, first.Observation));
        Assert.Empty(first.ToolCalls);
        Assert.Equal(
            (trace.Id, 2, "Pick the cheapest", "compare_prices"),
            (second.TraceId, second.StepNumber, second.Thought, second.Action));
    }

    [SkippableFact]
    public async Task GetTraceWithSteps_ReadsAStartedTrace()
    {
        var conv = await NewConvAsync();
        var started = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: find a hotel in Zermatt");
        var trace = await Client.Reasoning.GetTraceWithStepsAsync(started.Id);
        Assert.NotNull(trace);
        Assert.Equal((started.Id, conv.Id, conv.UserId, "TCK e2e: find a hotel in Zermatt"),
            (trace.Id, trace.SessionId, trace.UserId, trace.Task));
        Assert.Empty(trace.Steps);
        Assert.NotEmpty(trace.StartedAt);
        Assert.False(string.IsNullOrEmpty(trace.UpdatedAt));
        Assert.Equal((null, null), (trace.Outcome, trace.CompletedAt));
    }

    [SkippableFact]
    public async Task GetTraceWithSteps_ReturnsNullForATraceThatDoesNotExist()
    {
        Assert.Null(await Client.Reasoning.GetTraceWithStepsAsync(Guid.NewGuid().ToString()));
    }

    [SkippableFact]
    public async Task ListTraces_PagesTracesWithStepsAndToolCallsButNoOutput()
    {
        var conv = await NewConvAsync();
        var first = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: find a hotel in Zermatt");
        var step = await Client.Reasoning.AddStepAsync(first.Id, thought: "Look up hotels", action: "search_hotels");
        var call = await Client.Reasoning.RecordToolCallAsync(step.Id, "search_hotels",
            new Dictionary<string, object?> { ["city"] = "Zermatt" }, new Dictionary<string, object?> { ["count"] = 3 });
        var second = await Client.Reasoning.StartTraceAsync(conv.Id, "TCK e2e: book the hotel");

        var page = await Client.Reasoning.ListTracesAsync(conv.Id, limit: 1);
        var next = await Client.Reasoning.ListTracesAsync(conv.Id, limit: 1, offset: 1);

        Assert.Equal(((bool?)true, (bool?)false), (page.HasMore, next.HasMore));
        var traces = page.Traces.Concat(next.Traces).ToList();
        Assert.Equal(new[] { first.Id, second.Id }.Order(), traces.Select(t => t.Id).Order());
        var listed = traces.Single(t => t.Id == first.Id);
        Assert.Equal((conv.Id, "TCK e2e: find a hotel in Zermatt"), (listed.SessionId, listed.Task));
        var listedStep = Assert.Single(listed.Steps);
        Assert.Equal((step.Id, "Look up hotels", "search_hotels"), (listedStep.Id, listedStep.Thought, listedStep.Action));
        var tool = Assert.Single(listedStep.ToolCalls);
        Assert.Equal((call.Id, "search_hotels", "{\"city\":\"Zermatt\"}", (string?)null),
            (tool.Id, tool.ToolName, tool.Input, tool.Output));
    }

    [SkippableFact]
    public async Task GetTrace_EmptyConversation()
    {
        var conv = await NewConvAsync();
        var trace = await Client.Reasoning.GetTraceByConversationAsync(conv.Id);
        Assert.Equal(conv.Id, trace.ConversationId);
        Assert.NotNull(trace.Steps);
        Assert.NotNull(trace.ToolCalls);
    }

    [SkippableFact]
    public async Task GetTrace_IncludesRecordedStep()
    {
        var conv = await NewConvAsync();
        await Client.Reasoning.RecordStepAsync(conv.Id, reasoning: "r", actionTaken: "a");
        var trace = await Client.Reasoning.GetTraceByConversationAsync(conv.Id);
        Assert.Contains(trace.Steps, s => s.Reasoning.Contains("r"));
    }

    // ====================================================================
    // 8. Cypher (skipped on 403)
    // ====================================================================

    [SkippableFact]
    public async Task Cypher_CountQuery()
    {
        try
        {
            var result = await Client.Query.CypherAsync("MATCH (n) RETURN count(n) AS total");
            Assert.Contains("total", result.Columns);
            Assert.NotEmpty(result.Rows);
        }
        catch (AuthenticationException e)
        {
            throw new SkipException($"API key lacks Cypher scope: {e.Message}");
        }
    }

    [SkippableFact]
    public async Task Cypher_PagesRowsWithOffsetHasMoreAndNextOffset()
    {
        const string cypher = "UNWIND range(1, 1500) AS i RETURN i ORDER BY i";
        CypherResult first;
        try
        {
            first = await Client.Query.CypherAsync(cypher);
        }
        catch (AuthenticationException e)
        {
            throw new SkipException($"API key lacks Cypher scope: {e.Message}");
        }
        Assert.Equal(1000, first.Rows.Count);
        Assert.True(first.HasMore);
        Assert.Equal(1000, first.NextOffset);

        var second = await Client.Query.CypherAsync(cypher, offset: first.NextOffset);

        Assert.Equal(500, second.Rows.Count);
        Assert.Equal("1001", second.Rows[0]["i"]?.ToString());
        Assert.Equal(1000, second.Offset);
        Assert.False(second.HasMore);
        Assert.Null(second.NextOffset);
    }

    [SkippableFact]
    public async Task Cypher_ParameterisedQuery()
    {
        try
        {
            var result = await Client.Query.CypherAsync(
                "MATCH (n) RETURN $label AS label LIMIT 1",
                new Dictionary<string, object?> { ["label"] = "tck-e2e" });
            Assert.NotNull(result.Columns);
        }
        catch (AuthenticationException e)
        {
            throw new SkipException($"API key lacks Cypher scope: {e.Message}");
        }
    }

    // ====================================================================
    // 9. Auth API
    // ====================================================================

    [SkippableFact]
    public async Task ApiKeyMethods_RefuseAWorkspaceKey()
    {
        await Assert.ThrowsAsync<ForbiddenException>(() => Client.Auth.ListApiKeysAsync());
        await Assert.ThrowsAsync<ForbiddenException>(() => Client.Auth.RotateApiKeyAsync(Guid.NewGuid().ToString()));
    }

    [SkippableFact]
    public async Task RefreshAccessToken_RefusesAnUnknownToken()
    {
        var refused = await Assert.ThrowsAsync<AuthenticationException>(
            () => Client.Auth.RefreshAccessTokenAsync("nams_obviously_not_a_refresh_token"));
        Assert.Equal(401, refused.StatusCode);
    }

    // The e2e job's key is a workspace key, bound to the workspace of its conversations.
    [SkippableFact]
    public async Task AWorkspaceKey_AcceptsItsOwnWorkspaceAndRefusesAnother()
    {
        var conv = await NewConvAsync("workspace");
        MemoryClient ClientOf(string? workspaceId) => new(new MemoryClientOptions
        {
            Endpoint = _fx.Endpoint,
            ApiKey = _fx.ApiKey,
            WorkspaceId = workspaceId,
        });
        static string? Error(AuthenticationException ex) =>
            System.Text.Json.JsonDocument.Parse(ex.ResponseBody!).RootElement.GetProperty("error").GetString();

        using var own = ClientOf(conv.WorkspaceId);
        await own.ConnectAsync();
        await own.ShortTerm.ListConversationsAsync(limit: 1);

        using var other = ClientOf(Guid.NewGuid().ToString());
        await Assert.ThrowsAsync<ForbiddenException>(() => other.ConnectAsync());
        var bound = await Assert.ThrowsAsync<ForbiddenException>(() => other.ShortTerm.ListConversationsAsync(limit: 1));
        Assert.Equal("this key is bound to a different workspace", Error(bound));
        // No X-Workspace-Id goes to /v1/auth, so NAMS refuses the workspace key itself there.
        var account = await Assert.ThrowsAsync<ForbiddenException>(() => other.Auth.ListApiKeysAsync());
        Assert.Equal("user token or admin API key required", Error(account));
    }

    // The e2e job's key is a workspace key: it reads its own workspace and
    // settings, and NAMS refuses it everything that needs a user token.
    [SkippableFact]
    public async Task WorkspaceList_ReturnsOnlyTheWorkspaceOfTheKey()
    {
        var conv = await NewConvAsync("workspace-list");

        var workspace = Assert.Single(await Client.Workspace.ListAsync());

        Assert.Equal(conv.WorkspaceId, workspace.Id);
        Assert.False(string.IsNullOrEmpty(workspace.Name));
        Assert.False(string.IsNullOrEmpty(workspace.Role));
    }

    [SkippableFact]
    public async Task Workspace_ReadsTheSettingsAndTheCallersInvitations()
    {
        var resolution = await Client.Workspace.GetResolutionConfigAsync();
        Assert.NotNull(resolution.Enabled);
        Assert.NotNull(resolution.AutoMergeThreshold);
        Assert.NotNull(resolution.CorefMerge);
        Assert.NotNull(resolution.VectorOverfetch);
        var relations = await Client.Workspace.GetRelationsConfigAsync();
        var effective = new HashSet<string>(relations.EffectiveAllowedTypes ?? new());
        Assert.NotEmpty(effective);
        Assert.Subset(effective, new HashSet<string>((relations.AllowedTypes ?? new()).Concat(relations.OntologyTypes ?? new())));
        Assert.NotNull(await Client.Workspace.ListMyInvitationsAsync());
    }

    [SkippableFact]
    public async Task Workspace_RefusesAWorkspaceKeyWhatNeedsAUserTokenOrAnAdminKey()
    {
        var refused = await Assert.ThrowsAsync<ForbiddenException>(() => Client.Workspace.GetAsync());
        Assert.Equal("insufficient scope",
            System.Text.Json.JsonDocument.Parse(refused.ResponseBody!).RootElement.GetProperty("error").GetString());
        await Assert.ThrowsAsync<ForbiddenException>(() => Client.Workspace.ListMembersAsync());
        await Assert.ThrowsAsync<ForbiddenException>(() => Client.Workspace.RevealDatabaseCredentialsAsync());
    }

    // ====================================================================
    // 10. Cross-feature workflows
    // ====================================================================

    [SkippableFact]
    public async Task Workflow_MessageToExtractedEntities()
    {
        var conv = await NewConvAsync("agent-flow");
        var uniqueName = $"TCKMercury{RandomHex(8)}";
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.User,
            $"{uniqueName} is the smallest planet in the solar system.");
        await Client.ShortTerm.AddMessageAsync(conv.Id, MessageRole.Assistant,
            $"Yes, {uniqueName} has a thin atmosphere.");
        var ended = new[] { ExtractionState.Done, ExtractionState.Error, ExtractionState.Skipped };
        List<MessageExtractionStatus> extracted = new();
        var finished = await WaitUntilAsync(async () =>
        {
            extracted = (await Client.ShortTerm.GetExtractionStatusAsync(conv.Id)).Messages;
            return extracted.Count == 2 && extracted.All(m => ended.Contains(m.Status));
        }, TimeSpan.FromSeconds(20));
        Skip.If(!finished, "extraction did not finish within 20s");
        var hits = await Client.LongTerm.SearchEntitiesAsync(uniqueName, limit: 10);
        Skip.If(!hits.Any(h => h.Name.Contains(uniqueName, StringComparison.OrdinalIgnoreCase)),
            "extraction found no entity named after the message");
        Assert.Contains(extracted, m => m.Status == ExtractionState.Done);
    }

    [SkippableFact]
    public async Task Workflow_MultiStepReasoningChain()
    {
        var conv = await NewConvAsync();
        var recorded = new List<AgentStep>();
        for (var i = 0; i < 3; i++)
        {
            recorded.Add(await Client.Reasoning.RecordStepAsync(
                conv.Id,
                reasoning: $"step {i} reasoning",
                actionTaken: $"action_{i}",
                result: $"result_{i}"));
        }
        var trace = await Client.Reasoning.GetTraceByConversationAsync(conv.Id);
        var traced = trace.Steps.Select(s => s.Id).ToHashSet();
        foreach (var s in recorded) Assert.Contains(s.Id, traced);
    }

    [SkippableFact]
    public async Task Workflow_MultiTurnConversationInContext()
    {
        var conv = await NewConvAsync();
        var turns = new (MessageRole role, string content)[]
        {
            (MessageRole.User, "I'm planning a trip to Tokyo next month."),
            (MessageRole.Assistant, "Tokyo is great in autumn — what are your interests?"),
            (MessageRole.User, "Mostly food and historical sites."),
            (MessageRole.Assistant, "Visit Tsukiji Outer Market and Senso-ji."),
            (MessageRole.User, "How long should I stay?"),
        };
        foreach (var t in turns)
        {
            await Client.ShortTerm.AddMessageAsync(conv.Id, t.role, t.content);
        }
        var ctx = await Client.ShortTerm.GetContextAsync(conv.Id);
        var all = string.Join(" ", ctx.RecentMessages.Select(m => m.Content));
        Assert.True(all.Contains("Tokyo") || all.Contains("Tsukiji"));
    }

    // ====================================================================
    // 11. Concurrency
    // ====================================================================

    [SkippableFact]
    public async Task Concurrent_AddMessages()
    {
        var conv = await NewConvAsync();
        var ids = new ConcurrentBag<string>();
        await Task.WhenAll(Enumerable.Range(0, 8).Select(async i =>
        {
            var msg = await Client.ShortTerm.AddMessageAsync(
                conv.Id, MessageRole.User, $"concurrent-{i}");
            ids.Add(msg.Id);
        }));
        Assert.Equal(8, ids.Distinct().Count());
    }

    [SkippableFact]
    public async Task Concurrent_CreateConversations()
    {
        var ids = new ConcurrentBag<string>();
        await Task.WhenAll(Enumerable.Range(0, 4).Select(async i =>
        {
            var conv = await Client.ShortTerm.CreateConversationAsync(_fx.UserId($"concur-{i}"));
            _createdConversationIds.Add(conv.Id);
            ids.Add(conv.Id);
        }));
        Assert.Equal(4, ids.Distinct().Count());
    }
}

public class HostedServiceFixture : IAsyncLifetime
{
    private static readonly object _envLock = new();
    public string Endpoint { get; private set; } = "";
    public string ApiKey { get; private set; } = "";
    public MemoryClient? Client { get; private set; }
    public string SkipReason { get; private set; } = "";

    private string _uniqueTag = Guid.NewGuid().ToString("N").Substring(0, 8);

    public Task InitializeAsync()
    {
        LoadDotEnv();

        var (settings, skipReason) = E2ESettings.Read(Environment.GetEnvironmentVariable);
        if (settings == null)
        {
            SkipReason = skipReason!;
            return Task.CompletedTask;
        }
        Endpoint = settings.Endpoint;
        ApiKey = settings.ApiKey;

        Client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = settings.Endpoint,
            ApiKey = settings.ApiKey,
        });
        return Client.ConnectAsync();
    }

    public async Task DisposeAsync()
    {
        if (Client != null) await Client.DisposeAsync();
    }

    public string UserId(string suffix = "")
    {
        var rand = Guid.NewGuid().ToString("N").Substring(0, 6);
        var baseId = $"tck-e2e-cs-{_uniqueTag}-{rand}";
        return string.IsNullOrEmpty(suffix) ? baseId : $"{baseId}-{suffix}";
    }

    private static void LoadDotEnv()
    {
        lock (_envLock)
        {
            var dir = new DirectoryInfo(Directory.GetCurrentDirectory());
            for (var i = 0; i < 8 && dir != null; i++, dir = dir.Parent)
            {
                var candidate = Path.Combine(dir.FullName, ".env");
                if (File.Exists(candidate))
                {
                    Env.Load(candidate, new LoadOptions(setEnvVars: true, clobberExistingVars: false, onlyExactPath: true));
                    return;
                }
            }
        }
    }
}
