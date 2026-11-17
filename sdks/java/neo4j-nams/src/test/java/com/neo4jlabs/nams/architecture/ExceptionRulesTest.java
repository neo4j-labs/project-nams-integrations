package com.neo4jlabs.nams.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;

import com.neo4jlabs.nams.exception.MemoryClientException;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaType;
import com.tngtech.archunit.lang.ArchCondition;
import org.junit.jupiter.api.Test;

class ExceptionRulesTest {
    @Test
    void publicFailuresAreClientOwned() {
        classes()
                .that()
                .areAssignableTo(Throwable.class)
                .and()
                .arePublic()
                .should()
                .resideInAPackage("com.neo4jlabs.nams.exception")
                .andShould()
                .beAssignableTo(MemoryClientException.class)
                .andShould()
                .haveSimpleNameEndingWith("Exception")
                .because("ADR 0006 and ADR 0030: public failures belong to the client-owned hierarchy in"
                        + " com.neo4jlabs.nams.exception")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void noCheckedExceptionsInPublicSignatures() {
        var throwsOnlyUnchecked = ArchCondition.from(DescribedPredicate.<JavaCodeUnit>describe(
                "declare no checked exception",
                unit -> unit.getThrowsClause().getTypes().stream()
                        .map(JavaType::toErasure)
                        .noneMatch(type ->
                                type.isAssignableTo(Exception.class) && !type.isAssignableTo(RuntimeException.class))));
        codeUnits()
                .that()
                .arePublic()
                .should(throwsOnlyUnchecked)
                .because("ADR 0001 and ADR 0006: operations fail through futures and unchecked client exceptions")
                .check(ArchitectureClasses.MAIN);
    }
}
