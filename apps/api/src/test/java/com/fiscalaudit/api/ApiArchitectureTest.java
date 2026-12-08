package com.fiscalaudit.api;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Complementa a regra do maven-enforcer (ADR-010) no nível de código. */
@AnalyzeClasses(packages = "com.fiscalaudit.api", importOptions = ImportOption.DoNotIncludeTests.class)
class ApiArchitectureTest {

    @ArchTest
    static final ArchRule apiNaoAcessaConectores = noClasses()
            .should().dependOnClassesThat().resideInAPackage("com.fiscalaudit.connectors..")
            .because("integrações externas e certificados ficam somente no fiscal-worker (ADR-010)");
}
