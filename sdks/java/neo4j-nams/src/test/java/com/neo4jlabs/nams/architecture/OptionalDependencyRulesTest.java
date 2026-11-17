package com.neo4jlabs.nams.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.Test;

class OptionalDependencyRulesTest {
    @Test
    void frameworksOnlyInAdapters() {
        noClasses()
                .that()
                .resideOutsideOfPackage("..http.internal..")
                .and()
                .haveNameNotMatching("com\\.neo4jlabs\\.nams\\.MemoryClientConfiguration.*")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("org.springframework..", "reactor..")
                .because("ADR 0024 and ADR 0031: Spring is optional; only its adapters and the configuration builder"
                        + " refer to it")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void noJacksonOutsideHttp() {
        noClasses()
                .that()
                .resideOutsideOfPackage("com.neo4jlabs.nams.http")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("tools.jackson..", "com.fasterxml.jackson..")
                .because("ADR 0003 and ADR 0012: no public model needs Jackson; JSON binding stays in the http"
                        + " package")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void onlySharedJacksonAnnotationsOutsideCodecs() {
        noClasses()
                .that()
                .resideInAPackage("com.neo4jlabs.nams.http")
                .and()
                .haveNameNotMatching("com\\.neo4jlabs\\.nams\\.http\\.Jackson.*")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "tools.jackson..", "com.fasterxml.jackson.core..", "com.fasterxml.jackson.databind..")
                .because("ADR 0025: outside the codecs only com.fasterxml.jackson.annotation, which both Jackson"
                        + " majors read, is allowed")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void eachCodecUsesOneJacksonMajor() {
        var reason = "ADR 0025: each codec binds one Jackson major; Jackson 3 silently ignores Jackson 2 databind"
                + " annotations";
        noClasses()
                .that()
                .haveNameMatching("com\\.neo4jlabs\\.nams\\.http\\.Jackson3JsonCodec.*")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("com.fasterxml.jackson.core..", "com.fasterxml.jackson.databind..")
                .because(reason)
                .check(ArchitectureClasses.MAIN);
        noClasses()
                .that()
                .haveNameMatching("com\\.neo4jlabs\\.nams\\.http\\.Jackson2JsonCodec.*")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("tools.jackson..")
                .because(reason)
                .check(ArchitectureClasses.MAIN);
    }
}
