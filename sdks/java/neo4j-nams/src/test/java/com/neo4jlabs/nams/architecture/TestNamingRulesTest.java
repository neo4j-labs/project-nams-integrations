package com.neo4jlabs.nams.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import org.junit.jupiter.api.Test;
import org.junit.platform.commons.annotation.Testable;

class TestNamingRulesTest {
    @Test
    void testClassesEndInTestOrIT() {
        classes()
                .that(DescribedPredicate.<JavaClass>describe(
                        "have test methods",
                        type -> type.getMethods().stream()
                                .anyMatch(method -> method.isMetaAnnotatedWith(Testable.class))))
                .should()
                .haveSimpleNameEndingWith("Test")
                .orShould()
                .haveSimpleNameEndingWith("IT")
                .because("this build names Surefire tests *Test and Failsafe tests *IT; any other name risks being"
                        + " skipped")
                .check(ArchitectureClasses.TESTS);
    }
}
