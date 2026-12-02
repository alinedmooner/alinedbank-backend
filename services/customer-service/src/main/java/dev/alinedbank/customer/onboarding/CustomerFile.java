package dev.alinedbank.customer.onboarding;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A customer and the current state of their KYC file.
 *
 * @param id the customer
 * @param status their status
 * @param market {@code ES} or {@code MX}, once known
 * @param details their latest personal details, if any
 * @param detailsVersion the version of those details, 0 when none
 * @param detailsRecordedAt when those details were saved
 * @param verification their latest identity verification, if any
 * @param termsVersion the latest version of the terms they accepted, if any
 * @param privacyVersion the latest version of the privacy policy they accepted, if any
 * @param consentedAt when they last accepted a document
 * @param marketing their latest marketing choice
 * @param marketingVersion the version of that choice, 0 when none
 */
record CustomerFile(
    UUID id,
    String status,
    @Nullable String market,
    @Nullable PersonalDetails details,
    int detailsVersion,
    @Nullable Instant detailsRecordedAt,
    @Nullable Verification verification,
    @Nullable String termsVersion,
    @Nullable String privacyVersion,
    @Nullable Instant consentedAt,
    boolean marketing,
    int marketingVersion) {

  /** Status of a customer who has not submitted their application. */
  static final String PENDING_KYC = "PENDING_KYC";

  /**
   * Returns the status of the identity verification of the current personal details: one started
   * before the latest details does not count.
   *
   * @return {@code NOT_STARTED}, {@code IN_PROGRESS}, {@code APPROVED}, {@code REJECTED} or {@code
   *     MANUAL_REVIEW}
   */
  String identityVerification() {
    if (verification == null
        || detailsRecordedAt == null
        || !verification.startedAt().isAfter(detailsRecordedAt)) {
      return "NOT_STARTED";
    }
    return verification.outcome() == null ? "IN_PROGRESS" : verification.outcome();
  }

  /**
   * A verification at the KYC provider.
   *
   * @param id its identifier
   * @param sessionId the provider's session
   * @param providerUrl the provider's capture page, if any
   * @param startedAt when it started
   * @param outcome the provider's decision, once it arrived
   */
  record Verification(
      UUID id,
      String sessionId,
      @Nullable String providerUrl,
      Instant startedAt,
      @Nullable String outcome) {}
}
