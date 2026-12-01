package dev.alinedbank.platform.testsupport;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * Architecture rules every service checks with ArchUnit, so the conventions in {@code AGENTS.md}
 * are enforced rather than remembered.
 *
 * <p>Every rule passes on code bases that do not have the packages it targets, so a service without
 * a {@code domain} package still checks all of them. Typical use in a service's tests:
 *
 * <pre>{@code
 * @AnalyzeClasses(packages = "dev.alinedbank.ledger")
 * class ArchitectureTest {
 *   @ArchTest static final ArchRule common = CompositeArchRule.of(ArchitectureRules.common());
 * }
 * }</pre>
 */
public final class ArchitectureRules {

  /** Fully qualified name of Spring's {@code @Autowired}. */
  private static final String AUTOWIRED = "org.springframework.beans.factory.annotation.Autowired";

  /** Fully qualified name of Spring's {@code @Transactional}. */
  private static final String TRANSACTIONAL =
      "org.springframework.transaction.annotation.Transactional";

  /** Spring types that turn an exception into an HTTP response. */
  private static final String HTTP_ERROR_TYPES =
      "org\\.springframework\\.(web\\.server\\.ResponseStatusException"
          + "|web\\.ErrorResponseException|http\\.ProblemDetail)";

  /**
   * Dependencies are injected through constructors, so they can be final and tests can build the
   * object without a container.
   */
  public static final ArchRule NO_FIELD_INJECTION =
      noFields()
          .should()
          .beAnnotatedWith(AUTOWIRED)
          .because("dependencies are injected through constructors")
          .allowEmptyShould(true);

  /**
   * The current time comes from an injected {@link java.time.Clock}, so tests can control it and
   * every instant in a request comes from the same source.
   */
  public static final ArchRule NO_SYSTEM_CLOCK =
      noClasses()
          .should()
          .callMethod(Instant.class, "now")
          .orShould()
          .callMethod(LocalDate.class, "now")
          .orShould()
          .callMethod(LocalDateTime.class, "now")
          .orShould()
          .callMethod(LocalTime.class, "now")
          .orShould()
          .callMethod(OffsetDateTime.class, "now")
          .orShould()
          .callMethod(ZonedDateTime.class, "now")
          .orShould()
          .callMethod(System.class, "currentTimeMillis")
          .because("the current time comes from an injected Clock")
          .allowEmptyShould(true);

  /**
   * Only the web layer knows about HTTP; the rest throws domain exceptions that the web layer
   * translates into problem details.
   */
  public static final ArchRule NO_HTTP_ERRORS_OUTSIDE_WEB =
      noClasses()
          .that()
          .resideOutsideOfPackage("..web..")
          .should()
          .dependOnClassesThat()
          .haveNameMatching(HTTP_ERROR_TYPES)
          .because("only the web layer translates exceptions into HTTP responses")
          .allowEmptyShould(true);

  /**
   * Amounts and rates in the domain are exact: whole minor units or decimals, never binary floats.
   */
  public static final ArchRule NO_FLOATING_POINT_IN_DOMAIN =
      CompositeArchRule.of(
              noFields()
                  .that()
                  .areDeclaredInClassesThat()
                  .resideInAPackage("..domain..")
                  .should()
                  .haveRawType(double.class)
                  .orShould()
                  .haveRawType(float.class)
                  .orShould()
                  .haveRawType(Double.class)
                  .orShould()
                  .haveRawType(Float.class)
                  .allowEmptyShould(true))
          .and(
              noMethods()
                  .that()
                  .areDeclaredInClassesThat()
                  .resideInAPackage("..domain..")
                  .should()
                  .haveRawReturnType(double.class)
                  .orShould()
                  .haveRawReturnType(float.class)
                  .orShould()
                  .haveRawReturnType(Double.class)
                  .orShould()
                  .haveRawReturnType(Float.class)
                  .allowEmptyShould(true))
          .because("amounts and rates must be exact");

  /** Domain code is plain Java, so it can be tested and reasoned about without a framework. */
  public static final ArchRule DOMAIN_IS_FRAMEWORK_FREE =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "org.springframework..",
              "jakarta.persistence..",
              "jakarta.servlet..",
              "org.hibernate..",
              "tools.jackson..",
              "com.fasterxml.jackson..",
              "org.apache.kafka..")
          .because("the domain does not depend on frameworks")
          .allowEmptyShould(true);

  /** Not instantiable. */
  private ArchitectureRules() {}

  /**
   * Returns the rules that apply to every module.
   *
   * @return field injection, system clock, HTTP errors, floating point and framework-free domain
   */
  public static List<ArchRule> common() {
    return List.of(
        NO_FIELD_INJECTION,
        NO_SYSTEM_CLOCK,
        NO_HTTP_ERRORS_OUTSIDE_WEB,
        NO_FLOATING_POINT_IN_DOMAIN,
        DOMAIN_IS_FRAMEWORK_FREE);
  }

  /**
   * Restricts transaction boundaries to the given packages, usually the application layer, so a use
   * case is one transaction and repositories never open their own.
   *
   * @param packageIdentifiers ArchUnit package identifiers, for example {@code ..application..}
   * @return the rule, covering {@code @Transactional} on both classes and methods
   */
  public static ArchRule transactionsOnlyIn(String... packageIdentifiers) {
    return CompositeArchRule.of(
            noClasses()
                .that()
                .areAnnotatedWith(TRANSACTIONAL)
                .should()
                .resideOutsideOfPackages(packageIdentifiers)
                .allowEmptyShould(true))
        .and(
            noMethods()
                .that()
                .areAnnotatedWith(TRANSACTIONAL)
                .should()
                .beDeclaredInClassesThat()
                .resideOutsideOfPackages(packageIdentifiers)
                .allowEmptyShould(true))
        .because("transactions are opened by use cases");
  }
}
