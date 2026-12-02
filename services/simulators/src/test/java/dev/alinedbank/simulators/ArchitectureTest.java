package dev.alinedbank.simulators;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.CompositeArchRule;
import dev.alinedbank.platform.testsupport.ArchitectureRules;
import org.junit.jupiter.api.Test;

/** The simulators follow the rules every module follows. */
class ArchitectureTest {

  private static final JavaClasses SIMULATORS =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("dev.alinedbank.simulators");

  @Test
  void followsTheCommonRules() {
    CompositeArchRule.of(ArchitectureRules.common()).check(SIMULATORS);
  }
}
