package com.neo4jlabs.nams.architecture;

import static com.tngtech.archunit.core.domain.properties.HasModifiers.Predicates.modifier;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchCondition;
import java.lang.reflect.Executable;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UserScopeRulesTest {
    private static final DescribedPredicate<JavaCodeUnit> NOT_SYNTHETIC =
            DescribedPredicate.not(modifier(JavaModifier.SYNTHETIC));
    private static final ArchCondition<JavaCodeUnit> TAKE_A_USER = ArchCondition.from(DescribedPredicate.describe(
            "take a user ID, as a parameter named userId or in a request record, nested or not",
            UserScopeRulesTest::takesAUser));

    @Test
    void everyOverloadOfAMethodThatTakesAUserTakesOne() {
        methods()
                .that()
                .arePublic()
                .and(NOT_SYNTHETIC)
                .and(DescribedPredicate.<JavaMethod>describe(
                        "have an overload that takes a user ID",
                        method -> method.getOwner().getMethods().stream()
                                .filter(NOT_SYNTHETIC)
                                .filter(overload -> overload.getName().equals(method.getName()))
                                .anyMatch(UserScopeRulesTest::takesAUser)))
                .should(TAKE_A_USER)
                .because("ADR 0050: each call names its user, or passes null for every user's memory")
                .check(ArchitectureClasses.MAIN);
    }

    @Test
    void everyConstructorOfARequestThatCarriesAUserTakesOne() {
        constructors()
                .that()
                .arePublic()
                .and()
                .areDeclaredInClassesThat(DescribedPredicate.describe(
                        "are records that carry a user ID, nested or not, and that a namespace method takes",
                        UserScopeRulesTest::isARequestThatCarriesAUser))
                .should(TAKE_A_USER)
                .because("ADR 0050: each call names its user, or passes null for every user's memory")
                .check(ArchitectureClasses.MAIN);
    }

    private static boolean isARequestThatCarriesAUser(JavaClass type) {
        return carriesAUser(type.reflect())
                && type.getMethodsWithParameterTypeOfSelf().stream()
                        .anyMatch(method -> method.getOwner().isInterface());
    }

    private static boolean takesAUser(JavaCodeUnit unit) {
        return Arrays.stream(Executable.class.cast(unit.reflect()).getParameters())
                .anyMatch(parameter -> isNamedUserId(parameter) || carriesAUser(parameter.getType()));
    }

    private static boolean isNamedUserId(Parameter parameter) {
        if (!parameter.isNamePresent()) {
            throw new IllegalStateException(
                    "The client is compiled without -parameters, so " + parameter + " has no name to check");
        }
        return parameter.getName().equals("userId");
    }

    private static boolean carriesAUser(Class<?> type) {
        return carriesAUser(type, new HashSet<>());
    }

    private static boolean carriesAUser(Class<?> type, Set<Class<?>> seen) {
        return type.isRecord()
                && seen.add(type)
                && Arrays.stream(type.getRecordComponents())
                        .anyMatch(component ->
                                component.getName().equals("userId") || carriesAUser(component.getType(), seen));
    }
}
