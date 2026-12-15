package com.accessflow;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Executable architecture rules for the modular monolith. If a change breaks a module boundary
 * the build fails, so the structure described in the README cannot silently erode.
 */
@AnalyzeClasses(packages = "com.accessflow", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    /** Feature modules form a directed acyclic graph; cross-module side effects use events. */
    @ArchTest
    static final ArchRule modulesAreFreeOfCycles = slices().matching("com.accessflow.(*)..").should().beFreeOfCycles();

    @ArchTest
    static final ArchRule controllersDelegateToServicesNotRepositories = noClasses()
            .that().haveSimpleNameEndingWith("Controller")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
            .orShould().dependOnClassesThat().haveSimpleNameEndingWith("Queries");

    @ArchTest
    static final ArchRule servicesDoNotDependOnControllers = noClasses()
            .that().haveSimpleNameEndingWith("Service")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Controller");

    @ArchTest
    static final ArchRule entitiesDoNotDependOnTheWebLayer = noClasses()
            .that().areAnnotatedWith(Entity.class)
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "org.springframework.http..",
                    "jakarta.servlet..");

    @ArchTest
    static final ArchRule sharedKernelDependsOnNoFeatureModule = noClasses()
            .that().resideInAPackage("com.accessflow.common..")
            .should().dependOnClassesThat().resideInAnyPackage("com.accessflow.user..", "com.accessflow.resource..",
                    "com.accessflow.request..", "com.accessflow.grant..", "com.accessflow.audit..", "com.accessflow.auth..",
                    "com.accessflow.dashboard..", "com.accessflow.demo..");

    @ArchTest
    static final ArchRule nothingButTheDemoSeederDependsOnIt = noClasses()
            .that().resideOutsideOfPackage("com.accessflow.demo..")
            .should().dependOnClassesThat().resideInAPackage("com.accessflow.demo..");

    /** Business code reads time from the injected Clock so expiry and lockout logic stays testable. */
    @ArchTest
    static final ArchRule businessCodeUsesTheInjectedClock = noClasses()
            .that().resideInAnyPackage("com.accessflow.request..", "com.accessflow.grant..", "com.accessflow.auth..",
                    "com.accessflow.user..", "com.accessflow.resource..", "com.accessflow.dashboard..")
            .should().callMethod(Instant.class, "now");

    @ArchTest
    static final ArchRule constructorInjectionOnly = noFields().should().beAnnotatedWith(Autowired.class);
}
