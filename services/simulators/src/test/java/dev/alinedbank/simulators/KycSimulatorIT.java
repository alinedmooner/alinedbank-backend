package dev.alinedbank.simulators;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import dev.alinedbank.platform.testsupport.StubHttpServer;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The KYC provider simulator: the bank starts a verification session, which has no capture page for
 * the customer to visit, and shortly after the simulator calls the bank back with its decision,
 * with its own token ({@code kyc:decide}). The decision follows the applicant's last name, so tests
 * choose it: "Review" asks for manual review, "Reject" rejects, anything else approves.
 */
@SpringBootTest(properties = "simulators.kyc.decision-delay=50ms")
@AutoConfigureMockMvc
class KycSimulatorIT {

  static final StubHttpServer BANK =
      StubHttpServer.start(
          Map.of(
              "/token",
              "{\"access_token\": \"kyc-token\", \"token_type\": \"Bearer\", \"expires_in\": 300}"));

  @DynamicPropertySource
  static void bank(DynamicPropertyRegistry registry) {
    registry.add("CUSTOMER_SERVICE_URL", BANK::url);
    registry.add("PAYMENT_SERVICE_URL", BANK::url);
    registry.add("OAUTH_TOKEN_URI", () -> BANK.url() + "/token");
  }

  @Autowired MockMvcTester mvc;

  @Test
  void theDecisionFollowsTheLastNameAndComesBackWithTheProvidersToken() throws Exception {
    assertThat(decisionFor("Demo")).contains("\"outcome\":\"APPROVED\"");
    assertThat(decisionFor("Review")).contains("\"outcome\":\"MANUAL_REVIEW\"");
    assertThat(decisionFor("Rejected")).contains("\"outcome\":\"REJECTED\"");
  }

  @Test
  void aSessionNeedsTheApplicantsReference() {
    assertThat(
            mvc.post()
                .uri("/simulator/v1/kyc/sessions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lastName\": \"Demo\"}"))
        .hasStatus(422);
  }

  private String decisionFor(String lastName) throws Exception {
    MvcTestResult started =
        mvc.post()
            .uri("/simulator/v1/kyc/sessions")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"reference": "0b6f5d3e-8c7a-4d2b-9f1e-2a3b4c5d6e7f", "firstName": "Ana",
                 "lastName": "%s", "dateOfBirth": "1990-05-17", "taxId": "12345678Z", "country": "ES"}
                """
                    .formatted(lastName))
            .exchange();
    assertThat(started).hasStatusOk();
    String session = JsonPath.read(started.getResponse().getContentAsString(), "$.sessionId");
    assertThat(started).bodyJson().extractingPath("$.providerUrl").isNull();
    String path = "/internal/v1/identity-verifications/" + session + "/decision";
    for (int attempt = 0; attempt < 100 && BANK.received(path).isEmpty(); attempt++) {
      Thread.sleep(50);
    }
    List<StubHttpServer.Received> decisions = BANK.received(path);
    assertThat(decisions).hasSize(1);
    assertThat(decisions.getFirst().header("Authorization")).isEqualTo("Bearer kyc-token");
    return decisions.getFirst().body().replace(" ", "");
  }
}
