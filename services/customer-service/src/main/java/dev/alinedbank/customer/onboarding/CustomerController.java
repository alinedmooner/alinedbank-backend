package dev.alinedbank.customer.onboarding;

import dev.alinedbank.customer.onboarding.Onboarding.CustomerSummary;
import dev.alinedbank.platform.security.CurrentPrincipal;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/customers/me}: who the caller is, for the BFF's session: name, market, status
 * and locale.
 */
@RestController
class CustomerController {

  /** The use cases. */
  private final Onboarding onboarding;

  /**
   * Creates the controller.
   *
   * @param onboarding the use cases
   */
  CustomerController(Onboarding onboarding) {
    this.onboarding = onboarding;
  }

  /**
   * Describes the caller.
   *
   * @param caller the customer
   * @param token their token, for their first name until they give their details
   * @return who they are
   */
  @GetMapping("/api/v1/customers/me")
  CustomerSummary me(CurrentPrincipal caller, @AuthenticationPrincipal @Nullable Jwt token) {
    return onboarding.summary(
        OnboardingController.customer(caller),
        token == null ? null : token.getClaimAsString("given_name"));
  }
}
