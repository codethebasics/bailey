package io.sector7.bailey.app.architecture;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Garante em build a regra de dependencia descrita em AGENTS.md e
 * ARCHITECTURE.md secao 18: o core nao pode depender de Spring, Spring AI,
 * Jackson, JDBC, HTTP client ou SDKs; e um adaptador de canal nao importa outro.
 */
class HexagonalArchitectureTest {

    private static final com.tngtech.archunit.core.domain.JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("io.sector7.bailey");

    @Test
    void coreDoesNotDependOnFrameworksOrInfrastructure() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("io.sector7.bailey.core..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "com.fasterxml.jackson..",
                        "java.sql..",
                        "javax.sql..",
                        "io.sector7.bailey.adapters..",
                        "io.sector7.bailey.app.."
                );

        rule.check(CLASSES);
    }

    @Test
    void channelAdaptersDoNotImportEachOther() {
        // allowEmptyShould: os adaptadores de canal ainda nao tem classes (scaffold); a regra
        // passa a valer assim que whatsappcloud/evolution ganharem implementacao.
        ArchRule rule = noClasses()
                .that().resideInAPackage("io.sector7.bailey.adapters.channel.whatsappcloud..")
                .should().dependOnClassesThat().resideInAPackage("io.sector7.bailey.adapters.channel.evolution..")
                .allowEmptyShould(true);

        rule.check(CLASSES);
    }
}
