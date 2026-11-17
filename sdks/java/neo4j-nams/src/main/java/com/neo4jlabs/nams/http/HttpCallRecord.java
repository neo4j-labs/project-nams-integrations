package com.neo4jlabs.nams.http;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** An HTTP request with an absolute URI template. */
record HttpCallRecord(
        String method, String uriTemplate, Map<String, Object> uriVariables, Map<String, String> headers, Body body)
        implements HttpCall {
    private static final Pattern VARIABLE = Pattern.compile("\\{([^{}]+)\\}");
    private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "DELETE");

    HttpCallRecord {
        if (!METHODS.contains(method)) {
            throw new IllegalArgumentException("unsupported HTTP method: " + method);
        }
        uriVariables.forEach((name, value) -> {
            if (!(value instanceof UUID) && !(value instanceof Integer) && !(value instanceof String)) {
                throw new IllegalArgumentException("uri variable " + name + " must be a UUID, Integer, or String");
            }
        });
        uriVariables = Map.copyOf(uriVariables);
        headers = Map.copyOf(headers);
    }

    @Override
    public URI uri() {
        var matcher = VARIABLE.matcher(uriTemplate);
        var expanded = matcher.replaceAll(match -> {
            var name = match.group(1);
            if (!uriVariables.containsKey(name)) {
                throw new IllegalArgumentException("unbound uri variable: " + name);
            }
            var value = uriVariables.get(name);
            return value instanceof String string ? encode(string) : String.valueOf(value);
        });
        return URI.create(expanded);
    }

    private static String encode(String value) {
        var encoded = new StringBuilder();
        var hex = "0123456789ABCDEF";
        for (byte octet : value.getBytes(StandardCharsets.UTF_8)) {
            int character = octet & 0xff;
            if ((character >= 'A' && character <= 'Z')
                    || (character >= 'a' && character <= 'z')
                    || (character >= '0' && character <= '9')
                    || character == '-'
                    || character == '.'
                    || character == '_'
                    || character == '~') {
                encoded.append((char) character);
            } else {
                encoded.append('%').append(hex.charAt(character >>> 4)).append(hex.charAt(character & 15));
            }
        }
        return encoded.toString();
    }
}
