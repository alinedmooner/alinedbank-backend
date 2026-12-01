package dev.alinedbank.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.net.URI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

/** The pieces problem details are assembled from. */
class ProblemPartsTest {

  /** A trace id as the tracing library would put it in the logs (W3C Trace Context example). */
  private static final String LOGGED_TRACE_ID =
      "0af7651916cd43dd8448eb211c80319c"; // gitleaks:allow

  @AfterEach
  void clearLoggingContext() {
    MDC.clear();
  }

  @Test
  void theTraceIdComesFromTheLogsFirstThenFromTraceparent() {
    String header = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    assertThat(TraceIds.current(header)).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");

    MDC.put(TraceIds.MDC_KEY, LOGGED_TRACE_ID);
    assertThat(TraceIds.current(header)).isEqualTo(LOGGED_TRACE_ID);

    MDC.put(TraceIds.MDC_KEY, " ");
    assertThat(TraceIds.current(header)).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
  }

  @Test
  void ignoresTraceparentHeadersThatAreNotValid() {
    assertThat(TraceIds.current(null)).isNull();
    assertThat(TraceIds.current("garbage")).isNull();
    assertThat(TraceIds.current("00-00000000000000000000000000000000-00f067aa0ba902b7-01"))
        .isNull();
  }

  @Test
  void problemTypesHangFromAConfigurableBase() {
    assertThat(new PlatformWebProperties(null).problemType("insufficient_funds"))
        .isEqualTo(URI.create("https://alinedbank.example/problems/insufficient-funds"));
    assertThat(
            new PlatformWebProperties(URI.create("https://bank.test/errors"))
                .problemType("account_closed"))
        .isEqualTo(URI.create("https://bank.test/errors/account-closed"));
  }

  @Test
  void problemCodesMustBeSnakeCase() {
    for (String code : new String[] {"InsufficientFunds", "insufficient-funds", "_x", "x__y", ""}) {
      assertThatThrownBy(() -> new DomainException(ErrorCategory.CONFLICT, code, "message"))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  void constraintNamesBecomeSnakeCaseCodes() {
    assertThat(ProblemDetailsAdvice.snakeCase("NotBlank")).isEqualTo("not_blank");
    assertThat(ProblemDetailsAdvice.snakeCase("Positive")).isEqualTo("positive");
    assertThat(ProblemDetailsAdvice.snakeCase(null)).isEqualTo("invalid");
    assertThat(ProblemDetailsAdvice.snakeCase(" ")).isEqualTo("invalid");
  }

  @Test
  void everyCategoryHasAStatus() {
    for (ErrorCategory category : ErrorCategory.values()) {
      assertThat(
              ProblemDetailsAdvice.statusOf(category).is4xxClientError()
                  || ProblemDetailsAdvice.statusOf(category).is5xxServerError())
          .isTrue();
    }
  }
}
