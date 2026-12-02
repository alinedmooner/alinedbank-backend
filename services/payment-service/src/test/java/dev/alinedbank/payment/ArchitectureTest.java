package dev.alinedbank.payment;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.CompositeArchRule;
import dev.alinedbank.platform.testsupport.ArchitectureRules;
import org.junit.jupiter.api.Test;

/**
 * Ports and adapters, as in the ledger: the domain depends on nothing, the application on the
 * domain, adapters on both; nothing depends on an adapter. Plus the rules every module follows.
 */
class ArchitectureTest {

  private static final JavaClasses PAYMENT =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("dev.alinedbank.payment");

  @Test
  void followsTheCommonRules() {
    CompositeArchRule.of(ArchitectureRules.common())
        .and(ArchitectureRules.transactionsOnlyIn("..application.."))
        .check(PAYMENT);
  }

  @Test
  void dependenciesPointInwards() {
    layeredArchitecture()
        .consideringOnlyDependenciesInLayers()
        .layer("Domain")
        .definedBy("dev.alinedbank.payment.domain..")
        .layer("Application")
        .definedBy("dev.alinedbank.payment.application..")
        .layer("Adapters")
        .definedBy("dev.alinedbank.payment.adapter..")
        .layer("Boot")
        .definedBy("dev.alinedbank.payment")
        .whereLayer("Adapters")
        .mayOnlyBeAccessedByLayers("Boot")
        .whereLayer("Application")
        .mayOnlyBeAccessedByLayers("Adapters", "Boot")
        .whereLayer("Domain")
        .mayOnlyBeAccessedByLayers("Application", "Adapters", "Boot")
        .check(PAYMENT);
  }
}
