package dev.alinedbank.account;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.CompositeArchRule;
import dev.alinedbank.platform.testsupport.ArchitectureRules;
import org.junit.jupiter.api.Test;

/**
 * Layers per feature: each feature package holds its controllers, services and repositories;
 * features do not depend on each other in cycles, controllers are reached only over HTTP, and
 * transactions start in services. Plus the rules every module follows.
 */
class ArchitectureTest {

  private static final JavaClasses ACCOUNT =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("dev.alinedbank.account");

  @Test
  void followsTheCommonRules() {
    CompositeArchRule.of(ArchitectureRules.common()).check(ACCOUNT);
  }

  @Test
  void featuresHaveNoCycles() {
    slices().matching("dev.alinedbank.account.(*)..").should().beFreeOfCycles().check(ACCOUNT);
  }

  @Test
  void controllersAreReachedOnlyOverHttp() {
    noClasses()
        .that()
        .haveSimpleNameNotEndingWith("Controller")
        .should()
        .dependOnClassesThat()
        .haveSimpleNameEndingWith("Controller")
        .check(ACCOUNT);
  }

  @Test
  void transactionsStartInServices() {
    ArchitectureRules.transactionsOnlyIn("..accounts..").check(ACCOUNT);
  }
}
