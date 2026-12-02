package dev.alinedbank.customer.onboarding;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.error.FieldViolation;
import java.util.List;

/** The failures of onboarding, with the stable codes the front-end branches on. */
final class OnboardingFailures {

  /** Not instantiable. */
  private OnboardingFailures() {}

  /**
   * The application was already submitted; the KYC file is frozen.
   *
   * @return the failure (409)
   */
  static DomainException submitted() {
    return new DomainException(
        ErrorCategory.CONFLICT, "onboarding_submitted", "The application was already submitted");
  }

  /**
   * A step needs the personal details first.
   *
   * @return the failure (409)
   */
  static DomainException personalDetailsRequired() {
    return new DomainException(
        ErrorCategory.CONFLICT, "personal_details_required", "Save your personal details first");
  }

  /**
   * Not every step is complete.
   *
   * @return the failure (409)
   */
  static DomainException incomplete() {
    return new DomainException(
        ErrorCategory.CONFLICT, "onboarding_incomplete", "Complete every step before submitting");
  }

  /**
   * A tax identifier that is not valid in the market.
   *
   * @return the failure (422)
   */
  static DomainException invalidTaxId() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "invalid_tax_id",
        "The tax identifier is not valid",
        List.of(
            new FieldViolation(
                "taxId",
                "invalid_tax_id",
                "Enter a valid DNI or NIE in Spain, or CURP in Mexico")));
  }

  /**
   * An address outside the bank's markets.
   *
   * @return the failure (422)
   */
  static DomainException unsupportedMarket() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "unsupported_market",
        "The bank does not operate in that country yet");
  }

  /**
   * A customer under 18.
   *
   * @return the failure (422)
   */
  static DomainException underage() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "underage",
        "Customers must be adults",
        List.of(new FieldViolation("dateOfBirth", "underage", "You must be 18 or older")));
  }

  /**
   * A consent to a version of a legal document that is not the current one.
   *
   * @return the failure (422)
   */
  static DomainException outdatedDocument() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "outdated_document",
        "Accept the current versions of the legal documents");
  }

  /**
   * A decision for a session the bank never started.
   *
   * @return the failure (404)
   */
  static DomainException verificationNotFound() {
    return new DomainException(
        ErrorCategory.NOT_FOUND, "verification_not_found", "There is no such verification");
  }

  /**
   * A second, different decision for a verification.
   *
   * @return the failure (409)
   */
  static DomainException decisionConflict() {
    return new DomainException(
        ErrorCategory.CONFLICT,
        "decision_conflict",
        "The verification was already decided otherwise");
  }
}
