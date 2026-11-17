package com.neo4jlabs.nams.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import com.neo4jlabs.nams.architecture.ArchitectureClasses;
import com.tngtech.archunit.core.domain.JavaClass;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class ExceptionSerializationTest {
    static Stream<Class<?>> clientExceptions() {
        return ArchitectureClasses.MAIN.stream()
                .filter(type -> type.isAssignableTo(Throwable.class))
                .map(JavaClass::reflect);
    }

    @Test
    void findsExceptionsInEveryPackage() {
        assertThat(clientExceptions().map(Class::getName))
                .contains(MemoryClientException.class.getName(), "com.neo4jlabs.nams.http.JsonCodecException");
    }

    @ParameterizedTest
    @MethodSource("clientExceptions")
    void survivesSerialization(Class<?> type) throws Exception {
        var original = (Throwable) newInstance(type);
        var copy = (Throwable) roundTrip((Serializable) original);

        assertThat(copy).isExactlyInstanceOf(type).hasMessage(original.getMessage());
        assertThat(clientFields(copy)).isEqualTo(clientFields(original));
    }

    /**
     * Builds {@code type} through its declared constructor with the most parameters, passing one sample
     * value per parameter type: "x", 400, 100, Duration.ofSeconds(3), Map.of("Retry-After", List.of("3")),
     * new IllegalStateException("cause"). Fails naming the type when a parameter type has no sample value.
     */
    private static Object newInstance(Class<?> type) throws ReflectiveOperationException {
        Constructor<?> constructor = Arrays.stream(type.getDeclaredConstructors())
                .max(Comparator.comparingInt(Constructor::getParameterCount))
                .orElseThrow();
        constructor.setAccessible(true);
        var arguments = Arrays.stream(constructor.getParameterTypes())
                .map(parameter -> sample(type, parameter))
                .toArray();
        return constructor.newInstance(arguments);
    }

    private static Object sample(Class<?> type, Class<?> parameter) {
        if (parameter == String.class) {
            return "x";
        }
        if (parameter == int.class) {
            return 400;
        }
        if (parameter == Integer.class) {
            return 100;
        }
        if (parameter == Duration.class) {
            return Duration.ofSeconds(3);
        }
        if (parameter == Map.class) {
            return Map.of("Retry-After", List.of("3"));
        }
        if (parameter == Throwable.class) {
            return new IllegalStateException("cause");
        }
        return fail("%s has a constructor parameter of type %s with no sample value", type.getName(), parameter);
    }

    /** The values of the instance fields declared by classes under com.neo4jlabs.nams, keyed by Class.field. */
    private static Map<String, Object> clientFields(Object value) throws IllegalAccessException {
        var fields = new LinkedHashMap<String, Object>();
        for (Class<?> type = value.getClass();
                type.getName().startsWith("com.neo4jlabs.nams");
                type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    fields.put(type.getName() + "." + field.getName(), field.get(value));
                }
            }
        }
        return fields;
    }

    /** Writes {@code value} with Java serialization and reads it back. */
    private static Object roundTrip(Serializable value) throws IOException, ClassNotFoundException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return in.readObject();
        }
    }
}
