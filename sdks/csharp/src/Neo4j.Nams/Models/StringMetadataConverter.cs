using System.Text.Json;
using System.Text.Json.Serialization;

namespace Neo4j.Nams.Models;

/// <summary>
/// Reads a metadata value that is not a string as its JSON text: NAMS sends
/// strings only, but the TCK reference bridge adds a search's similarity as a
/// number.
/// </summary>
internal sealed class StringMetadataConverter : JsonConverter<Dictionary<string, string>>
{
    public override Dictionary<string, string>? Read(
        ref Utf8JsonReader reader, Type typeToConvert, JsonSerializerOptions options)
    {
        if (reader.TokenType == JsonTokenType.Null) return null;
        using var document = JsonDocument.ParseValue(ref reader);
        if (document.RootElement.ValueKind != JsonValueKind.Object)
            throw new JsonException("metadata must be a JSON object");
        var metadata = new Dictionary<string, string>();
        foreach (var property in document.RootElement.EnumerateObject())
        {
            metadata[property.Name] = property.Value.ValueKind == JsonValueKind.String
                ? property.Value.GetString()!
                : JsonSerializer.Serialize(property.Value);
        }
        return metadata;
    }

    public override void Write(
        Utf8JsonWriter writer, Dictionary<string, string> value, JsonSerializerOptions options)
    {
        writer.WriteStartObject();
        foreach (var (key, text) in value) writer.WriteString(key, text);
        writer.WriteEndObject();
    }
}
