package dev.alinedbank.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * Every error leaves the service as RFC 9457 problem details in the shape of the front-end's {@code
 * contracts/conventions.md}: {@code type}, {@code title}, {@code status}, {@code detail}, {@code
 * code}, {@code traceId} and, for validation, {@code errors[]}.
 */
@WebMvcTest(TestController.class)
@ImportAutoConfiguration(PlatformWebAutoConfiguration.class)
class ProblemDetailsTest {

  private static final String TRACEPARENT =
      "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

  @Autowired MockMvcTester mvc;

  @Test
  void aDomainNotFoundBecomesA404WithTheContractFields() {
    assertThat(mvc.get().uri("/test/accounts/acc_1").header("traceparent", TRACEPARENT))
        .hasStatus(404)
        .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .bodyJson()
        .satisfies(body -> {
          assertThat(body)
              .extractingPath("$.type")
              .isEqualTo("https://alinedbank.example/problems/account-not-found");
          assertThat(body).extractingPath("$.status").isEqualTo(404);
          assertThat(body).extractingPath("$.code").isEqualTo("account_not_found");
          assertThat(body).extractingPath("$.title").isEqualTo("Account not found");
          assertThat(body)
              .extractingPath("$.detail")
              .isEqualTo("We could not find the account acc_1.");
          assertThat(body)
              .extractingPath("$.traceId")
              .isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        });
  }

  @Test
  void titlesAndDetailsFollowAcceptLanguage() {
    assertThat(mvc.get().uri("/test/accounts/acc_1").header("Accept-Language", "es-ES"))
        .hasStatus(404)
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.title").isEqualTo("Cuenta no encontrada");
          assertThat(body).extractingPath("$.detail").isEqualTo("No encontramos la cuenta acc_1.");
        });
  }

  @Test
  void eachCategoryHasItsStatus() {
    assertThat(mvc.post().uri("/test/transfers/too-big"))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("insufficient_funds");
    assertThat(mvc.get().uri("/test/conflict"))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("account_closed");
    assertThat(mvc.get().uri("/test/forbidden"))
        .hasStatus(403)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("step_up_required");
    assertThat(mvc.get().uri("/test/unavailable"))
        .hasStatus(503)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("ledger_unavailable");
  }

  @Test
  void aCodeWithoutMessagesFallsBackToTheCategoryTitleAndTheExceptionMessage() {
    assertThat(mvc.get().uri("/test/conflict"))
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.title").isEqualTo("Conflict");
          assertThat(body).extractingPath("$.detail").isEqualTo("The account is closed");
        });
  }

  @Test
  void domainFieldViolationsAreListedInErrors() {
    assertThat(mvc.post().uri("/test/transfers/bad-iban"))
        .hasStatus(422)
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.code").isEqualTo("validation_failed");
          assertThat(body).extractingPath("$.errors[0].field").isEqualTo("creditor.iban");
          assertThat(body).extractingPath("$.errors[0].code").isEqualTo("invalid_iban");
          assertThat(body).extractingPath("$.errors[0].message").isEqualTo("Enter a valid IBAN.");
        });
  }

  @Test
  void beanValidationFailuresAre422WithOneErrorPerField() {
    assertThat(
            mvc.post()
                .uri("/test/transfers")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"creditor\": {\"iban\": \"\"}, \"amountMinor\": 0}"))
        .hasStatus(422)
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.code").isEqualTo("validation_failed");
          assertThat(body).extractingPath("$.errors.length()").isEqualTo(2);
          assertThat(body)
              .extractingPath("$.errors[?(@.field=='creditor.iban')].code")
              .asArray()
              .containsExactly("not_blank");
          assertThat(body)
              .extractingPath("$.errors[?(@.field=='amountMinor')].code")
              .asArray()
              .containsExactly("positive");
        });
  }

  @Test
  void malformedJsonIsA400() {
    assertThat(
            mvc.post()
                .uri("/test/transfers")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not json"))
        .hasStatus(400)
        .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("malformed_request");
  }

  @Test
  void anUnknownPathIsA404Problem() {
    assertThat(mvc.get().uri("/test/nowhere"))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("not_found");
  }

  @Test
  void otherFrameworkErrorsKeepTheirStatusWithAStableCode() {
    assertThat(mvc.delete().uri("/test/conflict"))
        .hasStatus(405)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("method_not_allowed");
    assertThat(mvc.post().uri("/test/transfers").contentType(MediaType.TEXT_PLAIN).content("hello"))
        .hasStatus(415)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("unsupported_media_type");
  }

  @Test
  void anUnexpectedFailureIsA500ThatRevealsNothing() {
    assertThat(mvc.get().uri("/test/boom"))
        .hasStatus(500)
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.code").isEqualTo("internal_error");
          assertThat(body.getJson()).doesNotContain("secret internal detail");
          assertThat(body.getJson()).doesNotContain("IllegalStateException");
        });
  }

  @Test
  void aMissingTraceparentLeavesTraceIdOut() {
    assertThat(mvc.get().uri("/test/accounts/acc_1"))
        .bodyJson()
        .satisfies(body -> assertThat(body.getJson()).doesNotContain("traceId"));
  }
}
