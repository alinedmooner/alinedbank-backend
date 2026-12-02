package dev.alinedbank.customer.onboarding;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The KYC provider's webhook: the decision on a verification session. Only the provider may call it
 * (scope {@code kyc:decide}); the same decision again is accepted, a different one refused.
 */
@RestController
class VerificationDecisionController {

  /** The use cases. */
  private final Onboarding onboarding;

  /**
   * Creates the controller.
   *
   * @param onboarding the use cases
   */
  VerificationDecisionController(Onboarding onboarding) {
    this.onboarding = onboarding;
  }

  /**
   * Records a decision.
   *
   * @param sessionId the provider's session
   * @param request the decision
   * @return the decision recorded
   */
  @PostMapping("/internal/v1/identity-verifications/{sessionId}/decision")
  @PreAuthorize("hasAuthority('SCOPE_kyc:decide')")
  DecisionRequest decide(
      @PathVariable String sessionId, @Valid @RequestBody DecisionRequest request) {
    onboarding.decide(sessionId, request.outcome().name(), request.reason());
    return request;
  }

  /** The provider's possible decisions. */
  enum Outcome {
    /** The documents match the details. */
    APPROVED,
    /** They do not, or the person is not who they say. */
    REJECTED,
    /** A person at the bank must look. */
    MANUAL_REVIEW
  }

  /**
   * A decision.
   *
   * @param outcome the decision
   * @param reason the provider's reason, if any
   */
  record DecisionRequest(@NotNull Outcome outcome, @Nullable @Size(max = 200) String reason) {}
}
