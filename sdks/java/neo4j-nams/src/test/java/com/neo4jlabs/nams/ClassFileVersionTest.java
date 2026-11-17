package com.neo4jlabs.nams;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The client targets Java 17, the minimum of the frameworks it supports; README.md records why. */
class ClassFileVersionTest {
    private static final int JAVA_17_MAJOR = 61;

    @Test
    void shippedClassesAreJava17Bytecode() throws IOException, URISyntaxException {
        Path classes = Path.of(MemoryClient.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        List<String> offenders = new ArrayList<>();
        int inspected = 0;

        try (Stream<Path> files = Files.walk(classes)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                inspected++;
                int major = majorVersion(file);
                if (major != JAVA_17_MAJOR) {
                    offenders.add(classes.relativize(file) + "=" + major);
                }
            }
        }

        assertThat(inspected).isPositive();
        assertThat(offenders).isEmpty();
    }

    private static int majorVersion(Path classFile) throws IOException {
        try (InputStream in = Files.newInputStream(classFile);
                DataInputStream data = new DataInputStream(in)) {
            data.readInt();
            data.readUnsignedShort();
            return data.readUnsignedShort();
        }
    }
}
