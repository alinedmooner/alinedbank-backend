package dev.alinedbank.customer.kyc;

import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The KYC provider that verifies a customer's identity against their documents. It decides later,
 * by calling the bank back with the session's decision.
 */
@FunctionalInterface
public interface KycProvider {

  /**
   * Starts a verification.
   *
   * @param customer the customer, as the provider's reference
   * @param applicant who the customer says they are
   * @return the provider's session
   * @throws dev.alinedbank.platform.error.DomainException {@code kyc_unavailable}
   */
  ProviderSession startVerification(UUID customer, Applicant applicant);

  /**
   * What the provider checks the documents against.
   *
   * @param firstName first name
   * @param lastName last names
   * @param dateOfBirth date of birth
   * @param taxId DNI, NIE or CURP
   * @param country the country of the address
   */
  record Applicant(
      String firstName, String lastName, LocalDate dateOfBirth, String taxId, String country) {}

  /**
   * A verification session at the provider.
   *
   * @param sessionId the provider's identifier, which its decision names
   * @param providerUrl the provider's capture page, if it hosts one
   */
  record ProviderSession(String sessionId, @Nullable String providerUrl) {}
}
