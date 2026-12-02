package dev.alinedbank.customer.onboarding;

import dev.alinedbank.customer.accounts.AccountOpener;
import dev.alinedbank.customer.kyc.KycProvider;
import dev.alinedbank.customer.kyc.KycProvider.Applicant;
import dev.alinedbank.customer.kyc.KycProvider.ProviderSession;
import dev.alinedbank.customer.onboarding.CustomerFile.Verification;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Onboarding, the customer's way from registration to their first account.
 *
 * <p>A registered customer is {@code PENDING_KYC}. They save personal details, which choose their
 * market; verify their identity with the KYC provider, which decides later through a webhook;
 * accept the current legal documents; and submit. An approved verification opens their first
 * account and makes them {@code ACTIVE}; one for manual review makes them {@code UNDER_REVIEW}. The
 * KYC file only grows, and new personal details need a new verification.
 *
 * <p>The KYC provider and account-service are called outside any database transaction. Submitting
 * opens the account before changing the status, so a failure leaves the customer able to submit
 * again, and account-service opens the account once.
 */
@Service
public class Onboarding {

  /** Verification outcomes with which an application may be submitted. */
  private static final Set<String> SUBMITTABLE_OUTCOMES = Set.of("APPROVED", "MANUAL_REVIEW");

  /** The file. */
  private final OnboardingRepository files;

  /** The KYC provider. */
  private final KycProvider kyc;

  /** account-service. */
  private final AccountOpener accounts;

  /** Runs the status change in one transaction. */
  private final TransactionTemplate transactions;

  /** The source of instants and of today's date. */
  private final Clock clock;

  /**
   * Creates the service.
   *
   * @param files the file
   * @param kyc the KYC provider
   * @param accounts account-service
   * @param transactions runs the status change in one transaction
   * @param clock the source of instants and of today's date
   */
  Onboarding(
      OnboardingRepository files,
      KycProvider kyc,
      AccountOpener accounts,
      TransactionTemplate transactions,
      Clock clock) {
    this.files = files;
    this.kyc = kyc;
    this.accounts = accounts;
    this.transactions = transactions;
    this.clock = clock;
  }

  /**
   * Returns where a customer's onboarding stands, registering them the first time.
   *
   * @param customer the customer
   * @return the onboarding
   */
  public OnboardingState state(UUID customer) {
    files.ensureCustomer(customer);
    return stateOf(files.load(customer));
  }

  /**
   * Saves a new version of the personal details.
   *
   * @param customer the customer
   * @param details the details
   * @return the onboarding
   * @throws dev.alinedbank.platform.error.DomainException {@code onboarding_submitted}, {@code
   *     unsupported_market}, {@code invalid_tax_id} or {@code underage}
   */
  public OnboardingState savePersonalDetails(UUID customer, PersonalDetails details) {
    CustomerFile file = pending(customer);
    String market = details.address().country();
    if (!market.equals("ES") && !market.equals("MX")) {
      throw OnboardingFailures.unsupportedMarket();
    }
    if (!TaxIds.isValid(market, details.taxId())) {
      throw OnboardingFailures.invalidTaxId();
    }
    if (Period.between(details.dateOfBirth(), LocalDate.now(clock)).getYears() < 18) {
      throw OnboardingFailures.underage();
    }
    files.saveDetails(customer, file.detailsVersion() + 1, details, market, now());
    return stateOf(files.load(customer));
  }

  /**
   * Starts an identity verification for the current personal details, or returns the one in
   * progress.
   *
   * @param customer the customer
   * @return the verification
   * @throws dev.alinedbank.platform.error.DomainException {@code onboarding_submitted}, {@code
   *     personal_details_required} or {@code kyc_unavailable}
   */
  public Verification startVerification(UUID customer) {
    CustomerFile file = pending(customer);
    PersonalDetails details = file.details();
    if (details == null) {
      throw OnboardingFailures.personalDetailsRequired();
    }
    Verification latest = file.verification();
    if (latest != null && "IN_PROGRESS".equals(file.identityVerification())) {
      return latest;
    }
    ProviderSession session =
        kyc.startVerification(
            customer,
            new Applicant(
                details.firstName(),
                details.lastName(),
                details.dateOfBirth(),
                details.taxId(),
                details.address().country()));
    Verification started =
        new Verification(
            UUID.randomUUID(), session.sessionId(), session.providerUrl(), now(), null);
    files.saveVerification(customer, started);
    return started;
  }

  /**
   * Records the KYC provider's decision. The same decision again changes nothing.
   *
   * @param sessionId the provider's session
   * @param outcome {@code APPROVED}, {@code REJECTED} or {@code MANUAL_REVIEW}
   * @param reason the provider's reason, if any
   * @throws dev.alinedbank.platform.error.DomainException {@code verification_not_found} or {@code
   *     decision_conflict}
   */
  public void decide(String sessionId, String outcome, @Nullable String reason) {
    Verification verification =
        files.verification(sessionId).orElseThrow(OnboardingFailures::verificationNotFound);
    if (verification.outcome() != null
        || !files.saveDecision(verification.id(), outcome, reason, now())) {
      String decided =
          files.verification(sessionId).map(Verification::outcome).orElse(verification.outcome());
      if (!outcome.equals(decided)) {
        throw OnboardingFailures.decisionConflict();
      }
    }
  }

  /**
   * Records the customer's acceptance of the current legal documents and their marketing choice.
   *
   * @param customer the customer
   * @param termsVersion the version of the terms accepted
   * @param privacyVersion the version of the privacy policy accepted
   * @param marketing whether they accept marketing
   * @return the onboarding
   * @throws dev.alinedbank.platform.error.DomainException {@code outdated_document}
   */
  public OnboardingState saveConsents(
      UUID customer, String termsVersion, String privacyVersion, boolean marketing) {
    files.ensureCustomer(customer);
    CustomerFile file = files.load(customer);
    if (!termsVersion.equals(current("TERMS")) || !privacyVersion.equals(current("PRIVACY"))) {
      throw OnboardingFailures.outdatedDocument();
    }
    files.saveConsents(
        customer, termsVersion, privacyVersion, marketing, file.marketingVersion() + 1, now());
    return stateOf(files.load(customer));
  }

  /**
   * Submits the application.
   *
   * @param customer the customer
   * @return the onboarding, {@code ACTIVE} or {@code UNDER_REVIEW}
   * @throws dev.alinedbank.platform.error.DomainException {@code onboarding_submitted}, {@code
   *     onboarding_incomplete} or {@code accounts_unavailable}
   */
  public OnboardingState submit(UUID customer) {
    CustomerFile file = pending(customer);
    if (!stateOf(file).canSubmit()) {
      throw OnboardingFailures.incomplete();
    }
    String next;
    if ("APPROVED".equals(file.identityVerification())) {
      accounts.openFirstAccount(customer, "MX".equals(file.market()) ? "MX_CURRENT" : "ES_CURRENT");
      next = "ACTIVE";
    } else {
      next = "UNDER_REVIEW";
    }
    Boolean changed =
        transactions.execute(
            status -> files.changeStatus(customer, CustomerFile.PENDING_KYC, next));
    if (!Boolean.TRUE.equals(changed)) {
      throw OnboardingFailures.submitted();
    }
    return stateOf(files.load(customer));
  }

  /**
   * Describes a customer for their session.
   *
   * @param customer the customer
   * @param givenName the first name in their token, used until they give their details
   * @return who they are
   */
  public CustomerSummary summary(UUID customer, @Nullable String givenName) {
    files.ensureCustomer(customer);
    CustomerFile file = files.load(customer);
    String market = file.market() == null ? "ES" : file.market();
    String name =
        file.details() != null ? file.details().firstName() : givenName == null ? "" : givenName;
    return new CustomerSummary(
        customer, name, market, file.status(), "MX".equals(market) ? "es-MX" : "es-ES");
  }

  /**
   * Loads a customer's file, failing if they already submitted.
   *
   * @param customer the customer
   * @return the file
   */
  private CustomerFile pending(UUID customer) {
    files.ensureCustomer(customer);
    CustomerFile file = files.load(customer);
    if (!CustomerFile.PENDING_KYC.equals(file.status())) {
      throw OnboardingFailures.submitted();
    }
    return file;
  }

  /**
   * Builds where onboarding stands from the file.
   *
   * @param file the file
   * @return the onboarding
   */
  private OnboardingState stateOf(CustomerFile file) {
    List<LegalDocument> documents = files.currentDocuments(LocalDate.now(clock));
    String verification = file.identityVerification();
    boolean consentsCurrent =
        Optional.ofNullable(file.termsVersion())
                .equals(Optional.ofNullable(current("TERMS", documents)))
            && Optional.ofNullable(file.privacyVersion())
                .equals(Optional.ofNullable(current("PRIVACY", documents)));
    boolean canSubmit =
        CustomerFile.PENDING_KYC.equals(file.status())
            && file.details() != null
            && SUBMITTABLE_OUTCOMES.contains(verification)
            && consentsCurrent;
    return new OnboardingState(file, verification, documents, canSubmit);
  }

  /**
   * Returns the current version of a legal document.
   *
   * @param type the document
   * @return its version, or {@code null} if none is in effect
   */
  private @Nullable String current(String type) {
    return current(type, files.currentDocuments(LocalDate.now(clock)));
  }

  /**
   * Finds the version of a document among the current ones.
   *
   * @param type the document
   * @param documents the current documents
   * @return its version, or {@code null}
   */
  private static @Nullable String current(String type, List<LegalDocument> documents) {
    return documents.stream()
        .filter(document -> document.type().equals(type))
        .map(LegalDocument::version)
        .findFirst()
        .orElse(null);
  }

  /**
   * Returns now at the precision PostgreSQL keeps.
   *
   * @return now, truncated to microseconds
   */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }

  /**
   * Where a customer's onboarding stands.
   *
   * @param file the customer's file
   * @param identityVerification the status of the verification of the current details
   * @param requiredDocuments the documents to accept, in their current versions
   * @param canSubmit whether every step is complete
   */
  public record OnboardingState(
      CustomerFile file,
      String identityVerification,
      List<LegalDocument> requiredDocuments,
      boolean canSubmit) {}

  /**
   * Who a customer is, for their session.
   *
   * @param id the customer
   * @param displayName the name to greet them with
   * @param market {@code ES} or {@code MX}
   * @param status their status
   * @param locale their locale
   */
  public record CustomerSummary(
      UUID id, String displayName, String market, String status, String locale) {}
}
