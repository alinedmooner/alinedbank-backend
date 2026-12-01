package dev.alinedbank.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.CompositeArchRule;
import dev.alinedbank.platform.testsupport.ArchitectureRules;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;

class SecurityRegistrationTest {

  @Test
  void servicesAreSecuredJustByDependingOnTheModule() {
    assertThat(ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader()))
        .contains(PlatformSecurityAutoConfiguration.class.getName());
  }

  @Test
  void followsTheCommonArchitectureRules() {
    CompositeArchRule.of(ArchitectureRules.common())
        .check(
            new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("dev.alinedbank.platform.security"));
  }
}
