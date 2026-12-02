package dev.alinedbank.customer.kyc;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** The KYC provider over HTTP (locally, the simulators). */
public class HttpKycProvider implements KycProvider {

  /** The client, with the provider's base URL. */
  private final RestClient client;

  /**
   * Creates the client.
   *
   * @param client a client with the provider's base URL
   */
  public HttpKycProvider(RestClient client) {
    this.client = client;
  }

  @Override
  public ProviderSession startVerification(UUID customer, Applicant applicant) {
    try {
      Started started =
          client
              .post()
              .uri("/simulator/v1/kyc/sessions")
              .contentType(MediaType.APPLICATION_JSON)
              .body(
                  new Start(
                      customer.toString(),
                      applicant.firstName(),
                      applicant.lastName(),
                      applicant.dateOfBirth(),
                      applicant.taxId(),
                      applicant.country()))
              .retrieve()
              .body(Started.class);
      if (started == null) {
        throw new IllegalStateException("The KYC provider started a session without saying which");
      }
      return new ProviderSession(started.sessionId(), started.providerUrl());
    } catch (RestClientException failure) {
      DomainException unavailable =
          new DomainException(
              ErrorCategory.UNAVAILABLE,
              "kyc_unavailable",
              "Identity verification is not available right now; try again in a moment");
      unavailable.initCause(failure);
      throw unavailable;
    }
  }

  /**
   * The provider's request.
   *
   * @param reference the customer
   * @param firstName first name
   * @param lastName last names
   * @param dateOfBirth date of birth
   * @param taxId tax identifier
   * @param country country of the address
   */
  record Start(
      String reference,
      String firstName,
      String lastName,
      LocalDate dateOfBirth,
      String taxId,
      String country) {}

  /**
   * The provider's answer.
   *
   * @param sessionId the session
   * @param providerUrl the capture page, if any
   */
  record Started(String sessionId, @org.jspecify.annotations.Nullable String providerUrl) {}
}
