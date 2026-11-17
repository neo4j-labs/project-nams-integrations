package com.neo4jlabs.nams.architecture;

import static com.tngtech.archunit.core.domain.properties.HasModifiers.Predicates.modifier;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchCondition;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ImmutabilityRulesTest {
    private static final Set<String> MUTABLE_FIELDS = Set.of("com.neo4jlabs.nams.http.CancelForwarding.cancelled");

    @Test
    void classesAreFinalOrSealed() {
        var finalOrSealed = ArchCondition.from(DescribedPredicate.<JavaClass>describe(
                "be final or sealed", type -> type.getModifiers().contains(JavaModifier.FINAL) || type.isSealed()));
        classes()
                .that()
                .areNotInterfaces()
                .and()
                .areNotEnums()
                .and()
                .areNotAnonymousClasses()
                .and()
                .areNotLocalClasses()
                .and()
                .doNotHaveFullyQualifiedName("com.neo4jlabs.nams.exception.MemoryClientException")
                .should(finalOrSealed)
                .because("ADR 0006, ADR 0012 and ADR 0030: client types are final or sealed; MemoryClientException"
                        + " is the open root of the failure hierarchy")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void fieldsAreFinal() {
        fields().that(DescribedPredicate.not(modifier(JavaModifier.SYNTHETIC)))
                .and(DescribedPredicate.not(modifier(JavaModifier.VOLATILE)))
                .and(DescribedPredicate.<JavaField>describe(
                        "are not declared in a Builder",
                        field -> !field.getOwner().getSimpleName().equals("Builder")))
                .and(DescribedPredicate.<JavaField>describe(
                        "are not listed as mutable", field -> !MUTABLE_FIELDS.contains(field.getFullName())))
                .should()
                .beFinal()
                .because("Effective Java Item 17: fields are final unless volatile, in a Builder, or listed in"
                        + " ImmutabilityRulesTest")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void noSetters() {
        methods()
                .that()
                .haveNameMatching("set[A-Z].*")
                .and()
                .haveRawReturnType(void.class)
                .and(DescribedPredicate.<JavaMethod>describe(
                        "take one parameter",
                        method -> method.getRawParameterTypes().size() == 1))
                .should()
                .notBePublic()
                .allowEmptyShould(true)
                .because("Effective Java Item 17: client types have no setters")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void noMutableCollectors() {
        var mutableCollectors = Set.of("toList", "toSet", "toMap");
        noClasses()
                .should()
                .callMethodWhere(DescribedPredicate.describe(
                        "target is Collectors.toList, toSet or toMap",
                        call -> call.getTargetOwner().isEquivalentTo(Collectors.class)
                                && mutableCollectors.contains(call.getName())))
                .because("ADR 0015: returned collections are unmodifiable; use Stream.toList() or"
                        + " Collectors.toUnmodifiable*")
                .check(ArchitectureClasses.MAIN);
    }
}
