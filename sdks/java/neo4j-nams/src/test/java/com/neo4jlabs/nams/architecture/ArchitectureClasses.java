package com.neo4jlabs.nams.architecture;

import com.neo4jlabs.nams.MemoryClient;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.net.URISyntaxException;
import java.nio.file.Path;

public final class ArchitectureClasses {
    public static final JavaClasses MAIN = importCodeSource(MemoryClient.class);
    public static final JavaClasses TESTS = importCodeSource(ArchitectureClasses.class);

    private ArchitectureClasses() {}

    static JavaClasses importCodeSource(Class<?> anchor) {
        try {
            return new ClassFileImporter()
                    .importPath(Path.of(anchor.getProtectionDomain()
                            .getCodeSource()
                            .getLocation()
                            .toURI()));
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
