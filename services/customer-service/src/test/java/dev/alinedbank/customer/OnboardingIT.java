package dev.alinedbank.customer;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Onboarding as the front-end's contract describes it. A registered customer is {@code
 * PENDING_KYC}; they save their personal details (which choose their market), verify their identity
 * with the KYC provider, accept the current legal documents and submit. An approved verification
 * makes them {@code ACTIVE} and opens their first account; a verification for manual review makes
 * them {@code UNDER_REVIEW}; a rejected one keeps them from submitting.
 */
class OnboardingIT extends CustomerIntegrationTest {

  @Autowired MockMvcTester mvc;

  private UUID customer;

  @BeforeEach
  void aNewCustomer() {
    customer = UUID.randomUUID();
  }

  @Test
  void aNewCustomerStartsWithNothingDone() {
    MvcTestResult onboarding = get("/api/v1/onboarding");

    assertThat(onboarding).hasStatusOk();
    assertThat(onboarding).bodyJson().extractingPath("$.status").isEqualTo("PENDING_KYC");
    assertThat(onboarding).bodyJson().extractingPath("$.personalDetails").isNull();
    assertThat(onboarding)
        .bodyJson()
        .extractingPath("$.identityVerification")
        .isEqualTo("NOT_STARTED");
    assertThat(onboarding).bodyJson().extractingPath("$.consents").isNull();
    assertThat(onboarding).bodyJson().extractingPath("$.requiredDocuments.length()").isEqualTo(2);
    assertThat(onboarding)
        .bodyJson()
        .extractingPath("$.requiredDocuments[0].version")
        .isEqualTo("2026-11");
    assertThat(onboarding).bodyJson().extractingPath("$.canSubmit").isEqualTo(false);
  }

  @Test
  void anApprovedCustomerBecomesActiveWithTheirFirstAccount() throws Exception {
    assertThat(saveDetails("Ana", "12345678Z", "ES", adult())).hasStatusOk();
    String session = startVerification();
    assertThat(VERIFICATIONS).contains(customer);

    assertThat(decide(session, "APPROVED")).hasStatusOk();
    assertThat(decide(session, "APPROVED")).hasStatusOk();
    assertThat(decide(session, "REJECTED")).hasStatus(409);
    assertThat(saveConsents("2026-11")).hasStatusOk();
    assertThat(get("/api/v1/onboarding")).bodyJson().extractingPath("$.canSubmit").isEqualTo(true);

    MvcTestResult submitted = submit();

    assertThat(submitted).hasStatusOk();
    assertThat(submitted).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
    assertThat(OPENED).containsOnlyOnce(customer + " ES_CURRENT");
    assertThat(submit())
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("onboarding_submitted");
    assertThat(saveDetails("Ana", "12345678Z", "ES", adult())).hasStatus(409);
    MvcTestResult me = get("/api/v1/customers/me");
    assertThat(me).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
    assertThat(me).bodyJson().extractingPath("$.market").isEqualTo("ES");
    assertThat(me).bodyJson().extractingPath("$.displayName").isEqualTo("Ana");
  }

  @Test
  void aMexicanCustomerGetsAMexicanAccount() throws Exception {
    assertThat(saveDetails("Luis", "HEGG560427MVZRRL04", "MX", adult())).hasStatusOk();
    decide(startVerification(), "APPROVED");
    saveConsents("2026-11");

    assertThat(submit()).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
    assertThat(OPENED).contains(customer + " MX_CURRENT");
  }

  @Test
  void aVerificationForManualReviewPutsTheCustomerUnderReview() throws Exception {
    saveDetails("Ana", "12345678Z", "ES", adult());
    decide(startVerification(), "MANUAL_REVIEW");
    saveConsents("2026-11");

    assertThat(submit()).bodyJson().extractingPath("$.status").isEqualTo("UNDER_REVIEW");
    assertThat(OPENED).noneMatch(opened -> opened.startsWith(customer.toString()));
  }

  @Test
  void aRejectedVerificationCannotBeSubmittedButCanBeTriedAgain() throws Exception {
    saveDetails("Ana", "12345678Z", "ES", adult());
    decide(startVerification(), "REJECTED");
    saveConsents("2026-11");

    assertThat(get("/api/v1/onboarding"))
        .bodyJson()
        .extractingPath("$.identityVerification")
        .isEqualTo("REJECTED");
    assertThat(submit())
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("onboarding_incomplete");
    String retry = startVerification();
    assertThat(get("/api/v1/onboarding"))
        .bodyJson()
        .extractingPath("$.identityVerification")
        .isEqualTo("IN_PROGRESS");
    decide(retry, "APPROVED");
    assertThat(submit()).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
  }

  @Test
  void newPersonalDetailsNeedANewVerification() throws Exception {
    saveDetails("Ana", "12345678Z", "ES", adult());
    decide(startVerification(), "APPROVED");

    saveDetails("Ana María", "12345678Z", "ES", adult());

    assertThat(get("/api/v1/onboarding"))
        .bodyJson()
        .extractingPath("$.identityVerification")
        .isEqualTo("NOT_STARTED");
    assertThat(get("/api/v1/onboarding"))
        .bodyJson()
        .extractingPath("$.personalDetails.firstName")
        .isEqualTo("Ana María");
  }

  @Test
  void stepsAreCheckedAndOrdered() {
    assertThat(startVerificationResult())
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("personal_details_required");
    assertThat(saveDetails("Ana", "12345678A", "ES", adult()))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("invalid_tax_id");
    assertThat(saveDetails("Ana", "12345678Z", "FR", adult()))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("unsupported_market");
    assertThat(
            saveDetails("Ana", "12345678Z", "ES", LocalDate.now(Clock.systemUTC()).minusYears(17)))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("underage");
    assertThat(saveConsents("1999-01"))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("outdated_document");
    assertThat(submit()).hasStatus(409);
  }

  @Test
  void onlyTheKycProviderDecidesAndOnlyCustomersOnboard() {
    assertThat(
            mvc.post()
                .uri("/internal/v1/identity-verifications/kyc-x/decision")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_accounts:read")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\": \"APPROVED\"}"))
        .hasStatus(403);
    assertThat(decide("kyc-unknown", "APPROVED"))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("verification_not_found");
    assertThat(
            mvc.get()
                .uri("/api/v1/onboarding")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_kyc:decide"))))
        .hasStatus(403);
  }

  @Test
  void refusalsHaveTitlesAndPointAtTheFieldToFix() {
    MvcTestResult taxId = saveDetails("Ana", "12345678A", "ES", adult());
    assertThat(taxId).bodyJson().extractingPath("$.title").isEqualTo("Check your tax identifier");
    assertThat(taxId).bodyJson().extractingPath("$.errors[0].field").isEqualTo("taxId");

    MvcTestResult underage =
        saveDetails("Ana", "12345678Z", "ES", LocalDate.now(Clock.systemUTC()).minusYears(17));
    assertThat(underage).bodyJson().extractingPath("$.errors[0].field").isEqualTo("dateOfBirth");

    assertThat(
            mvc.put()
                .uri("/api/v1/onboarding/personal-details")
                .with(asCustomer())
                .header("Accept-Language", "es-ES")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"firstName": "Ana", "lastName": "Demo", "dateOfBirth": "1990-05-17",
                     "nationality": "ES", "taxId": "12345678A",
                     "address": {"line1": "Calle Mayor 1", "city": "Madrid",
                                 "postalCode": "28013", "country": "ES"}}
                    """))
        .bodyJson()
        .extractingPath("$.title")
        .isEqualTo("Revisa tu documento de identidad");
  }

  private static LocalDate adult() {
    return LocalDate.of(1990, 5, 17);
  }

  private MvcTestResult get(String uri) {
    return mvc.get().uri(uri).with(asCustomer()).exchange();
  }

  private MvcTestResult saveDetails(
      String firstName, String taxId, String country, LocalDate born) {
    return mvc.put()
        .uri("/api/v1/onboarding/personal-details")
        .with(asCustomer())
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"firstName": "%s", "lastName": "Demo", "dateOfBirth": "%s", "nationality": "%s",
             "taxId": "%s",
             "address": {"line1": "Calle Mayor 1", "city": "Madrid", "postalCode": "28013",
                         "country": "%s"}}
            """
                .formatted(firstName, born, country, taxId, country))
        .exchange();
  }

  private MvcTestResult startVerificationResult() {
    return mvc.post().uri("/api/v1/onboarding/identity-verification").with(asCustomer()).exchange();
  }

  private String startVerification() throws Exception {
    MvcTestResult started = startVerificationResult();
    assertThat(started).hasStatus(201);
    assertThat(started).bodyJson().extractingPath("$.status").isEqualTo("IN_PROGRESS");
    assertThat(started).bodyJson().extractingPath("$.providerUrl").isNotNull();
    return requireNonNull(JsonPath.read(started.getResponse().getContentAsString(), "$.id"));
  }

  private MvcTestResult decide(String session, String outcome) {
    return mvc.post()
        .uri("/internal/v1/identity-verifications/" + session + "/decision")
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_kyc:decide")))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"outcome\": \"" + outcome + "\"}")
        .exchange();
  }

  private MvcTestResult saveConsents(String version) {
    return mvc.put()
        .uri("/api/v1/onboarding/consents")
        .with(asCustomer())
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"termsVersion\": \""
                + version
                + "\", \"privacyVersion\": \""
                + version
                + "\", \"marketing\": false}")
        .exchange();
  }

  private MvcTestResult submit() {
    return mvc.post().uri("/api/v1/onboarding/submit").with(asCustomer()).exchange();
  }

  private org.springframework.test.web.servlet.request.RequestPostProcessor asCustomer() {
    return jwt()
        .jwt(token ->
            token
                .subject(customer.toString())
                .claim("customer_id", customer.toString())
                .claim("given_name", "Ana"));
  }
}
