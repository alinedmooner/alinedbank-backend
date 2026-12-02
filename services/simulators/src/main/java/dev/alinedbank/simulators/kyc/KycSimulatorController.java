package dev.alinedbank.simulators.kyc;

import dev.alinedbank.platform.security.ServiceRestClients;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Plays a KYC provider: {@code POST /simulator/v1/kyc/sessions} starts a verification and, after
 * {@code simulators.kyc.decision-delay}, the simulator calls customer-service's webhook with its
 * own token ({@code kyc:decide}). The decision follows the applicant's last name so that tests and
 * developers choose it: one containing "review" asks for manual review, one containing "reject"
 * rejects, any other approves.
 */
@RestController
class KycSimulatorController {

  /** Where failed deliveries are logged. */
  private static final Logger LOG = LoggerFactory.getLogger(KycSimulatorController.class);

  /** customer-service, with the provider's token. */
  private final RestClient bank;

  /** The delays and addresses. */
  private final KycProperties properties;

  /**
   * Creates the simulator.
   *
   * @param clients builds clients with the provider's token
   * @param properties the delays and addresses
   */
  KycSimulatorController(ServiceRestClients clients, KycProperties properties) {
    this.bank = clients.forRegistration(properties.registration(), properties.customerServiceUrl());
    this.properties = properties;
  }

  /**
   * Starts a verification and schedules its decision.
   *
   * @param request who to verify
   * @return the session
   */
  @PostMapping("/simulator/v1/kyc/sessions")
  Session start(@Valid @RequestBody SessionRequest request) {
    String sessionId = "kyc-" + UUID.randomUUID();
    String outcome = outcomeFor(request.lastName());
    Thread.ofVirtual().name("kyc-decision-" + sessionId).start(() -> deliver(sessionId, outcome));
    return new Session(
        sessionId, properties.publicUrl() + "/simulator/v1/kyc/sessions/" + sessionId + "/capture");
  }

  /**
   * Chooses the decision from the last name.
   *
   * @param lastName the applicant's last name
   * @return {@code MANUAL_REVIEW}, {@code REJECTED} or {@code APPROVED}
   */
  static String outcomeFor(String lastName) {
    String name = lastName.toLowerCase(Locale.ROOT);
    if (name.contains("review")) {
      return "MANUAL_REVIEW";
    }
    return name.contains("reject") ? "REJECTED" : "APPROVED";
  }

  /**
   * Waits as a provider would, then delivers the decision. A failed delivery is logged; a real
   * provider would retry.
   *
   * @param sessionId the session
   * @param outcome the decision
   */
  private void deliver(String sessionId, String outcome) {
    try {
      Thread.sleep(properties.decisionDelay());
      bank.post()
          .uri("/internal/v1/identity-verifications/{session}/decision", sessionId)
          .contentType(MediaType.APPLICATION_JSON)
          .body(new Decision(outcome, "Simulated decision"))
          .retrieve()
          .toBodilessEntity();
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    } catch (RestClientException failure) {
      LOG.warn("The bank did not take the KYC decision of {}", sessionId, failure);
    }
  }

  /**
   * Who to verify.
   *
   * @param reference the bank's reference of the applicant
   * @param firstName first name
   * @param lastName last names; they choose the decision
   * @param dateOfBirth date of birth
   * @param taxId tax identifier
   * @param country country of the address
   */
  record SessionRequest(
      @NotBlank String reference,
      @NotBlank String firstName,
      @NotBlank String lastName,
      @NotNull LocalDate dateOfBirth,
      @NotBlank String taxId,
      @NotBlank String country) {}

  /**
   * A started session.
   *
   * @param sessionId the session
   * @param providerUrl the capture page the customer would visit
   */
  record Session(String sessionId, @Nullable String providerUrl) {}

  /**
   * A decision, as the bank's webhook takes it.
   *
   * @param outcome {@code APPROVED}, {@code REJECTED} or {@code MANUAL_REVIEW}
   * @param reason why
   */
  record Decision(String outcome, String reason) {}
}
