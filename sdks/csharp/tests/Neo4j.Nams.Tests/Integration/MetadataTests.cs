using Xunit;

namespace Neo4j.Nams.Tests.Integration;

/// <summary>
/// NAMS stores conversation and message metadata as strings only. The TCK
/// reference bridge also sends other values, such as a search's similarity.
/// </summary>
[Trait("Category", "Integration")]
public class MetadataTests
{
    private const string TypedMetadata = """{"text":"x","similarity":0.87,"active":true,"nested":{"a":1}}""";

    private static readonly Dictionary<string, string> MetadataAsText = new()
    {
        ["text"] = "x",
        ["similarity"] = "0.87",
        ["active"] = "true",
        ["nested"] = """{"a":1}""",
    };

    [Fact]
    public async Task AValueThatIsNotAStringIsReadFromSearchResultsAsItsJsonText()
    {
        using var server = new OneReplyServer(200,
            $$"""[{"id":"m1","role":"user","content":"hi","metadata":{{TypedMetadata}}}]""");
        using var client = server.Client(path: "");

        var found = await client.ShortTerm.SearchMessagesAsync("hi");

        Assert.Equal(MetadataAsText, Assert.Single(found).Metadata);
    }

    [Fact]
    public async Task AValueThatIsNotAStringIsReadFromAConversationAsItsJsonText()
    {
        using var server = new OneReplyServer(200,
            $$"""{"id":"c1","session_id":"s1","messages":[],"metadata":{{TypedMetadata}}}""");
        using var client = server.Client(path: "");

        var conversation = await client.ShortTerm.GetConversationAsync("s1");

        Assert.Equal(MetadataAsText, conversation.Metadata);
    }
}
