package com.neo4jlabs.nams.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchCondition;
import org.junit.jupiter.api.Test;

class PackageLayoutRulesTest {
    private static final String ROOT = "com.neo4jlabs.nams";

    @Test
    void capabilityPackagesFollowTheDependencyMatrix() {
        layeredArchitecture()
                .consideringOnlyDependenciesInLayers()
                .layer("Root")
                .definedBy(ROOT)
                .layer("Auth")
                .definedBy(ROOT + ".auth..")
                .layer("Conversation")
                .definedBy(ROOT + ".conversation..")
                .layer("Entity")
                .definedBy(ROOT + ".entity..")
                .layer("Ontology")
                .definedBy(ROOT + ".ontology..")
                .layer("Query")
                .definedBy(ROOT + ".query..")
                .layer("Reasoning")
                .definedBy(ROOT + ".reasoning..")
                .layer("Review")
                .definedBy(ROOT + ".review..")
                .layer("Skill")
                .definedBy(ROOT + ".skill..")
                .layer("User")
                .definedBy(ROOT + ".user..")
                .layer("Workspace")
                .definedBy(ROOT + ".workspace..")
                .layer("Exception")
                .definedBy(ROOT + ".exception..")
                .layer("Http")
                .definedBy(ROOT + ".http")
                .layer("HttpInternal")
                .definedBy(ROOT + ".http.internal..")
                .whereLayer("Auth")
                .mayOnlyAccessLayers("Root", "Exception")
                .whereLayer("Entity")
                .mayOnlyAccessLayers("Root", "Exception")
                .whereLayer("Ontology")
                .mayOnlyAccessLayers("Root", "Exception")
                .whereLayer("Query")
                .mayOnlyAccessLayers("Root", "Exception")
                .whereLayer("Review")
                .mayOnlyAccessLayers("Root", "Exception")
                .whereLayer("Skill")
                .mayOnlyAccessLayers("Root", "Exception")
                .whereLayer("User")
                .mayOnlyAccessLayers("Root", "Exception")
                .whereLayer("Workspace")
                .mayOnlyAccessLayers("Root", "Exception")
                .whereLayer("Conversation")
                .mayOnlyAccessLayers("Root", "Exception", "Reasoning")
                .whereLayer("Reasoning")
                .mayOnlyAccessLayers("Root", "Exception", "Entity")
                .whereLayer("Exception")
                .mayNotAccessAnyLayer()
                .whereLayer("Http")
                .mayOnlyAccessLayers(
                        "Root",
                        "Auth",
                        "Conversation",
                        "Entity",
                        "Ontology",
                        "Query",
                        "Reasoning",
                        "Review",
                        "Skill",
                        "User",
                        "Workspace",
                        "Exception")
                .whereLayer("HttpInternal")
                .mayOnlyAccessLayers("Http")
                .whereLayer("HttpInternal")
                .mayOnlyBeAccessedByLayers("Root")
                .because("ADR 0022 and ADR 0029: capability packages use only the root, exception, and the packages"
                        + " they own; only the root uses http.internal")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void publicSignaturesDoNotExposeInternalTypes() {
        var internal = resideInAPackage("..http.internal..");
        var exposesNoInternalType = ArchCondition.from(DescribedPredicate.<JavaCodeUnit>describe(
                "expose no http.internal type",
                unit -> unit.getRawParameterTypes().stream().noneMatch(internal)
                        && !internal.test(unit.getRawReturnType())));
        codeUnits()
                .that()
                .arePublic()
                .and()
                .areDeclaredInClassesThat(DescribedPredicate.<JavaClass>describe(
                        "public and outside http.internal",
                        type -> type.getModifiers().contains(JavaModifier.PUBLIC) && !internal.test(type)))
                .should(exposesNoInternalType)
                .because("ADR 0022 and ADR 0024: http.internal is an unsupported implementation surface")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void everyClassIsUnderTheClientPackage() {
        classes()
                .should()
                .resideInAPackage(ROOT + "..")
                .because("every client class lives under com.neo4jlabs.nams; the org.neo4j.agentmemory names in"
                        + " older ADRs are stale")
                .check(ArchitectureClasses.MAIN);
    }
}
