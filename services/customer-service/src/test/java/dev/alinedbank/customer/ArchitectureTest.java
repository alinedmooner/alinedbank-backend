package dev.alinedbank.customer;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.CompositeArchRule;
import dev.alinedbank.platform.testsupport.ArchitectureRules;
import org.junit.jupiter.api.Test;

/**
 * Layers per feature: features have no cycles, controllers are reached only over HTTP, transactions
 * start in the onboarding feature; plus the rules every module follows.
 */
class ArchitectureTest {

  private static final JavaClasses CUSTOMER =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("dev.alinedbank.customer");

  @Test
  void followsTheCommonRules() {
    CompositeArchRule.of(ArchitectureRules.common())
        .and(ArchitectureRules.transactionsOnlyIn("..onboarding.."))
        .check(CUSTOMER);
  }

  @Test
  void featuresHaveNoCycles() {
    slices().matching("dev.alinedbank.customer.(*)..").should().beFreeOfCycles().check(CUSTOMER);
  }

  @Test
  void controllersAreReachedOnlyOverHttp() {
    noClasses()
        .that()
        .haveSimpleNameNotEndingWith("Controller")
        .should()
        .dependOnClassesThat()
        .haveSimpleNameEndingWith("Controller")
        .check(CUSTOMER);
  }
}
