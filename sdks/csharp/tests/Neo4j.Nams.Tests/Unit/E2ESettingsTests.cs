using Neo4j.Nams.Tests.E2E;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class E2ESettingsTests
{
    private const string Dev = "https://nams.development.example.test/v1";

    private static Func<string, string?> Env(Dictionary<string, string> values) =>
        name => values.TryGetValue(name, out var value) ? value : null;

    [Fact]
    public void ReadsEndpointKeyAndUserPrefix()
    {
        var (settings, skipReason) = E2ESettings.Read(Env(new()
        {
            ["MEMORY_ENDPOINT"] = $" {Dev} ",
            ["MEMORY_API_KEY"] = " key ",
            ["MEMORY_E2E_USER_ID"] = "e2e-7-1-cs",
        }));
        Assert.Null(skipReason);
        Assert.Equal(new E2ESettings(Dev, "key", "e2e-7-1-cs"), settings);
    }

    [Fact]
    public void UsesTheSuitePrefixWhenNoneIsSet()
    {
        var (settings, _) = E2ESettings.Read(Env(new()
        {
            ["MEMORY_ENDPOINT"] = Dev,
            ["MEMORY_API_KEY"] = "key",
        }));
        Assert.Equal("tck-e2e-cs", settings?.UserIdPrefix);
    }

    [Fact]
    public void SkipsWithoutAnEndpointInsteadOfUsingProduction()
    {
        var (settings, skipReason) = E2ESettings.Read(Env(new() { ["MEMORY_API_KEY"] = "key" }));
        Assert.Null(settings);
        Assert.Equal("MEMORY_ENDPOINT is not set", skipReason);
    }

    [Fact]
    public void SkipsWithoutAKey()
    {
        var (_, skipReason) = E2ESettings.Read(Env(new()
        {
            ["MEMORY_ENDPOINT"] = Dev,
            ["MEMORY_API_KEY"] = "  ",
        }));
        Assert.Equal("MEMORY_API_KEY is not set", skipReason);
    }

    [Fact]
    public void NamesBothVariablesWhenBothAreMissing()
    {
        var (_, skipReason) = E2ESettings.Read(Env(new()));
        Assert.Equal("MEMORY_API_KEY and MEMORY_ENDPOINT are not set", skipReason);
    }
}
