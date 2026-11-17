package com.neo4jlabs.nams.architecture;

import static com.tngtech.archunit.core.domain.properties.HasModifiers.Predicates.modifier;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchCondition;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OptionalUsageRulesTest {
    @Test
    void noOptionalFields() {
        noFields()
                .should()
                .haveRawType(Optional.class)
                .because("ADR 0012: Optional is a return type, never stored state")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void noOptionalParameters() {
        var takesNoOptional = ArchCondition.from(DescribedPredicate.<JavaCodeUnit>describe(
                "take no Optional parameter",
                unit -> unit.getRawParameterTypes().stream().noneMatch(type -> type.isEquivalentTo(Optional.class))));
        codeUnits()
                .that(DescribedPredicate.not(modifier(JavaModifier.SYNTHETIC)))
                .should(takesNoOptional)
                .because("ADR 0012: Optional is a return type, never a parameter")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void recordOptionalViewsAreNamedGetComponent() {
        var namedGetComponent = ArchCondition.from(DescribedPredicate.<JavaMethod>describe(
                "be named get plus a capitalised record component name",
                method -> Arrays.stream(method.getOwner().reflect().getRecordComponents())
                        .map(RecordComponent::getName)
                        .anyMatch(name -> method.getName().equals("get" + capitalised(name)))));
        methods()
                .that()
                .arePublic()
                .and()
                .haveRawReturnType(Optional.class)
                .and()
                .areDeclaredInClassesThat()
                .areRecords()
                .should(namedGetComponent)
                .because("ADR 0012: a record's Optional view is getX() for its component x")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void noOptionalGet() {
        noClasses()
                .should()
                .callMethod(Optional.class, "get")
                .because("Effective Java Item 55: use map, orElse or orElseThrow instead of Optional.get()")
                .check(ArchitectureClasses.MAIN);
    }

    private static String capitalised(String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
