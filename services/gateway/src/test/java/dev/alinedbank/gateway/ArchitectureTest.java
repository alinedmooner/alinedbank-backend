package dev.alinedbank.gateway;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.CompositeArchRule;
import dev.alinedbank.platform.testsupport.ArchitectureRules;
import org.junit.jupiter.api.Test;

/** The gateway follows the rules every module follows. */
class ArchitectureTest {

  private static final JavaClasses GATEWAY =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("dev.alinedbank.gateway");

  @Test
  void followsTheCommonRules() {
    CompositeArchRule.of(ArchitectureRules.common()).check(GATEWAY);
  }
}
