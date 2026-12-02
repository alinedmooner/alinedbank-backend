package dev.alinedbank.customer.onboarding;

import dev.alinedbank.customer.onboarding.CustomerFile.Verification;
import dev.alinedbank.customer.onboarding.Onboarding.OnboardingState;
import dev.alinedbank.platform.security.CurrentPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The front-end's onboarding ({@code /onboarding} in its contract), for customers only. */
@RestController
@RequestMapping("/api/v1/onboarding")
class OnboardingController {

  /** The use cases. */
  private final Onboarding onboarding;

  /**
   * Creates the controller.
   *
   * @param onboarding the use cases
   */
  OnboardingController(Onboarding onboarding) {
    this.onboarding = onboarding;
  }

  /**
   * Where the caller's onboarding stands.
   *
   * @param caller the customer
   * @return the onboarding
   */
  @GetMapping
  OnboardingView get(CurrentPrincipal caller) {
    return OnboardingView.of(onboarding.state(customer(caller)));
  }

  /**
   * Saves the caller's personal details.
   *
   * @param caller the customer
   * @param request the details
   * @return the onboarding
   */
  @PutMapping("/personal-details")
  OnboardingView savePersonalDetails(
      CurrentPrincipal caller, @Valid @RequestBody PersonalDetailsRequest request) {
    return OnboardingView.of(onboarding.savePersonalDetails(customer(caller), request.details()));
  }

  /**
   * Starts the caller's identity verification.
   *
   * @param caller the customer
   * @return the verification session
   */
  @PostMapping("/identity-verification")
  @ResponseStatus(HttpStatus.CREATED)
  SessionView startIdentityVerification(CurrentPrincipal caller) {
    Verification verification = onboarding.startVerification(customer(caller));
    return new SessionView(
        verification.sessionId(),
        verification.outcome() == null ? "IN_PROGRESS" : verification.outcome(),
        verification.providerUrl());
  }

  /**
   * Records the caller's consents.
   *
   * @param caller the customer
   * @param request the versions accepted and the marketing choice
   * @return the onboarding
   */
  @PutMapping("/consents")
  OnboardingView saveConsents(
      CurrentPrincipal caller, @Valid @RequestBody ConsentsRequest request) {
    return OnboardingView.of(
        onboarding.saveConsents(
            customer(caller),
            request.termsVersion(),
            request.privacyVersion(),
            request.marketing()));
  }

  /**
   * Submits the caller's application.
   *
   * @param caller the customer
   * @return the onboarding
   */
  @PostMapping("/submit")
  OnboardingView submit(CurrentPrincipal caller) {
    return OnboardingView.of(onboarding.submit(customer(caller)));
  }

  /**
   * Reads the caller's customer identifier.
   *
   * @param caller the caller
   * @return the customer
   */
  static UUID customer(CurrentPrincipal caller) {
    return UUID.fromString(caller.requireCustomerId());
  }

  /**
   * Personal details, as the front-end's {@code PersonalDetails} schema describes them.
   *
   * @param firstName first name
   * @param lastName last names
   * @param dateOfBirth date of birth
   * @param nationality ISO 3166-1 alpha-2
   * @param taxId DNI, NIE or CURP, in any case and with or without spaces or hyphens
   * @param address the address
   */
  record PersonalDetailsRequest(
      @NotBlank @Size(max = 60) String firstName,
      @NotBlank @Size(max = 80) String lastName,
      @NotNull LocalDate dateOfBirth,
      @NotNull @Pattern(regexp = "[A-Z]{2}") String nationality,
      @NotBlank @Size(max = 20) String taxId,
      @NotNull @Valid AddressRequest address) {

    /**
     * Converts to the details, with the tax identifier normalised.
     *
     * @return the details
     */
    PersonalDetails details() {
      return new PersonalDetails(
          firstName.strip(),
          lastName.strip(),
          dateOfBirth,
          nationality,
          taxId.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT),
          new PersonalDetails.Address(
              address.line1().strip(),
              address.line2(),
              address.city().strip(),
              address.postalCode().strip(),
              address.region(),
              address.country()));
    }
  }

  /**
   * An address, as the front-end's {@code Address} schema describes it.
   *
   * @param line1 street and number
   * @param line2 the rest, if any
   * @param city city
   * @param postalCode postal code
   * @param region province or state, if any
   * @param country ISO 3166-1 alpha-2
   */
  record AddressRequest(
      @NotBlank @Size(max = 100) String line1,
      @Nullable @Size(max = 100) String line2,
      @NotBlank @Size(max = 60) String city,
      @NotBlank @Size(max = 10) String postalCode,
      @Nullable @Size(max = 60) String region,
      @NotNull @Pattern(regexp = "[A-Z]{2}") String country) {}

  /**
   * Consents, as the front-end's {@code ConsentsInput} schema describes them.
   *
   * @param termsVersion the version of the terms accepted
   * @param privacyVersion the version of the privacy policy accepted
   * @param marketing whether marketing is accepted
   */
  record ConsentsRequest(
      @NotBlank String termsVersion, @NotBlank String privacyVersion, boolean marketing) {}

  /**
   * An identity verification session, as the front-end's {@code IdentityVerificationSession}
   * describes it.
   *
   * @param id the provider's session
   * @param status its status
   * @param providerUrl the provider's capture page, if any
   */
  record SessionView(String id, String status, @Nullable String providerUrl) {}

  /**
   * The onboarding, as the front-end's {@code Onboarding} schema describes it.
   *
   * @param status the customer's status
   * @param personalDetails the current personal details, if any
   * @param identityVerification the status of their verification
   * @param consents what they accepted, if they accepted both documents
   * @param requiredDocuments the documents to accept, in their current versions
   * @param canSubmit whether every step is complete
   */
  record OnboardingView(
      String status,
      @Nullable PersonalDetails personalDetails,
      String identityVerification,
      @Nullable ConsentsView consents,
      List<DocumentView> requiredDocuments,
      boolean canSubmit) {

    /**
     * Maps the onboarding.
     *
     * @param state the onboarding
     * @return its view
     */
    static OnboardingView of(OnboardingState state) {
      CustomerFile file = state.file();
      ConsentsView consents =
          file.termsVersion() == null || file.privacyVersion() == null || file.consentedAt() == null
              ? null
              : new ConsentsView(
                  file.termsVersion(), file.privacyVersion(), file.marketing(), file.consentedAt());
      return new OnboardingView(
          file.status(),
          file.details(),
          state.identityVerification(),
          consents,
          state.requiredDocuments().stream()
              .map(
                  document -> new DocumentView(document.type(), document.version(), document.url()))
              .toList(),
          state.canSubmit());
    }
  }

  /**
   * Consents, as the front-end's {@code Consents} schema describes them.
   *
   * @param termsVersion the version of the terms accepted
   * @param privacyVersion the version of the privacy policy accepted
   * @param marketing the marketing choice
   * @param acceptedAt when the documents were last accepted
   */
  record ConsentsView(
      String termsVersion, String privacyVersion, boolean marketing, Instant acceptedAt) {}

  /**
   * A legal document, as the front-end's {@code LegalDocument} schema describes it.
   *
   * @param type {@code TERMS} or {@code PRIVACY}
   * @param version its version
   * @param url where to read it
   */
  record DocumentView(String type, String version, String url) {}
}
