package dev.alinedbank.platform.testsupport;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Each rule accepts the clean fixtures and rejects the fixtures written to break it. */
class ArchitectureRulesTest {

  private static final String FIXTURES = "dev.alinedbank.platform.testsupport.fixtures";
  private static final JavaClasses CLEAN =
      new ClassFileImporter().importPackages(FIXTURES + ".clean");
  private static final JavaClasses VIOLATIONS =
      new ClassFileImporter().importPackages(FIXTURES + ".violations");

  static Stream<ArchRule> rules() {
    return Stream.concat(
        ArchitectureRules.common().stream(),
        Stream.of(ArchitectureRules.transactionsOnlyIn("..application..")));
  }

  @ParameterizedTest
  @MethodSource("rules")
  void acceptsCodeThatFollowsTheRule(ArchRule rule) {
    assertThatCode(() -> rule.check(CLEAN)).doesNotThrowAnyException();
  }

  @ParameterizedTest
  @MethodSource("rules")
  void rejectsCodeThatBreaksTheRule(ArchRule rule) {
    assertThatThrownBy(() -> rule.check(VIOLATIONS)).isInstanceOf(AssertionError.class);
  }

  @ParameterizedTest
  @MethodSource("rules")
  void passesOnCodeBasesWithoutThePackagesItTargets(ArchRule rule) {
    JavaClasses onlyDomain = new ClassFileImporter().importPackages(FIXTURES + ".clean.domain");

    assertThatCode(() -> rule.check(onlyDomain)).doesNotThrowAnyException();
  }
}
