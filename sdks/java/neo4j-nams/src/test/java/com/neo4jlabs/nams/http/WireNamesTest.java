package com.neo4jlabs.nams.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.architecture.ArchitectureClasses;
import com.tngtech.archunit.core.domain.JavaClass;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WireNamesTest {
    /** JSON names that no component can take: Java keywords, and the {@code $} of a JSON Schema keyword. */
    private static final Map<String, String> KEYWORD_NAMES =
            Map.of("enumValues", "enum", "defaultValue", "default", "schema", "$schema");

    @Test
    void jsonPropertyNamesAreTheSnakeCaseOfTheirComponents() throws ReflectiveOperationException {
        var mismatches = new ArrayList<String>();
        var checked = 0;
        for (JavaClass javaClass : ArchitectureClasses.MAIN) {
            if (!javaClass.isRecord() || !javaClass.getPackageName().equals("com.neo4jlabs.nams.http")) {
                continue;
            }
            for (RecordComponent component : javaClass.reflect().getRecordComponents()) {
                var field = javaClass.reflect().getDeclaredField(component.getName());
                var annotation = field.getAnnotation(JsonProperty.class);
                if (annotation == null && !component.getName().contains("_")) {
                    continue;
                }
                checked++;
                var expected = KEYWORD_NAMES.getOrDefault(component.getName(), snakeCase(component.getName()));
                var actual = annotation == null ? "" : annotation.value();
                if (!actual.equals(expected)) {
                    mismatches.add(javaClass.getSimpleName() + "." + component.getName());
                }
            }
        }

        assertThat(checked).isPositive();
        assertThat(mismatches).isEmpty();
    }

    @Test
    void snakeCaseInsertsAnUnderscoreBeforeEachCapital() {
        assertThat(snakeCase("refreshToken")).isEqualTo("refresh_token");
        assertThat(snakeCase("durationMs")).isEqualTo("duration_ms");
        assertThat(snakeCase("id")).isEqualTo("id");
    }

    private static String snakeCase(String camelCase) {
        var snake = new StringBuilder();
        for (int i = 0; i < camelCase.length(); i++) {
            char c = camelCase.charAt(i);
            if (Character.isUpperCase(c)) {
                snake.append('_').append(Character.toLowerCase(c));
            } else {
                snake.append(c);
            }
        }
        return snake.toString();
    }
}
