package com.rupesh.rag.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

class ArchitectureRulesTest {

    private final JavaClasses applicationClasses = new ClassFileImporter().importPackages("com.rupesh.rag");

    @Test
    void webApiDoesNotReachDirectlyIntoPersistence() {
        noClasses()
                .that().resideInAPackage("..api..")
                .should().dependOnClassesThat().resideInAnyPackage("..repository..", "..entity..")
                .check(applicationClasses);
    }

    @Test
    void persistenceDoesNotDependOnWebApi() {
        noClasses()
                .that().resideInAnyPackage("..repository..", "..entity..")
                .should().dependOnClassesThat().resideInAPackage("..api..")
                .check(applicationClasses);
    }
}
