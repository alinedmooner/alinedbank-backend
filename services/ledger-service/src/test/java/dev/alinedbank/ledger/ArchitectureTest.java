package dev.alinedbank.ledger;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.CompositeArchRule;
import dev.alinedbank.platform.testsupport.ArchitectureRules;
import org.junit.jupiter.api.Test;

/**
 * Ports and adapters: the domain depends on nothing, the application on the domain, and adapters on
 * the application; nothing depends on an adapter. Plus the rules every module follows.
 */
class ArchitectureTest {

  private static final JavaClasses LEDGER =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("dev.alinedbank.ledger");

  @Test
  void followsTheCommonRules() {
    CompositeArchRule.of(ArchitectureRules.common())
        .and(ArchitectureRules.transactionsOnlyIn("..application.."))
        .check(LEDGER);
  }

  @Test
  void dependenciesPointInwards() {
    layeredArchitecture()
        .consideringOnlyDependenciesInLayers()
        .layer("Domain")
        .definedBy("dev.alinedbank.ledger.domain..")
        .layer("Application")
        .definedBy("dev.alinedbank.ledger.application..")
        .layer("Adapters")
        .definedBy("dev.alinedbank.ledger.adapter..")
        .layer("Boot")
        .definedBy("dev.alinedbank.ledger")
        .whereLayer("Adapters")
        .mayOnlyBeAccessedByLayers("Boot")
        .whereLayer("Application")
        .mayOnlyBeAccessedByLayers("Adapters", "Boot")
        .whereLayer("Domain")
        .mayOnlyBeAccessedByLayers("Application", "Adapters", "Boot")
        .check(LEDGER);
  }
}
