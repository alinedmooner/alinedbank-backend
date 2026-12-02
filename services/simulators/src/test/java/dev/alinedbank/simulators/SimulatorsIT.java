package dev.alinedbank.simulators;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import dev.alinedbank.platform.testsupport.StubHttpServer;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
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
 * The rail simulator: a developer or a test asks it for an incoming payment, and it sends the bank
 * a credit transfer as a rail would, with the rail's own client-credentials token ({@code
 * rail:inbound}), and answers with the bank's status report. It invents a message id unless given
 * one, so a test can also replay a message.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SimulatorsIT {

  static final StubHttpServer BANK =
      StubHttpServer.start(
          Map.of(
              "/token",
              "{\"access_token\": \"rail-token\", \"token_type\": \"Bearer\", \"expires_in\": 300}",
              "/internal/v1/rails/SEPA/credit-transfers",
              "{\"messageId\": \"echo\", \"status\": \"ACSC\", \"reasonCode\": null}"));

  @DynamicPropertySource
  static void bank(DynamicPropertyRegistry registry) {
    registry.add("PAYMENT_SERVICE_URL", BANK::url);
    registry.add("OAUTH_TOKEN_URI", () -> BANK.url() + "/token");
  }

  @Autowired MockMvcTester mvc;

  @BeforeEach
  void forget() {
    BANK.clear();
  }

  @Test
  void anIncomingPaymentReachesTheBankAsARailMessageWithTheRailsToken() throws Exception {
    MvcTestResult report =
        mvc.post()
            .uri("/simulator/v1/rail/SEPA/incoming")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"creditorIdentifier": "ES80 9999 0001 4500 0000 0001", "creditorName": "Ana Demo",
                 "amountMinor": 125050, "currency": "EUR", "debtorName": "Acme GmbH",
                 "debtorIdentifier": "DE89370400440532013000", "remittanceInformation": "Invoice 7"}
                """)
            .exchange();

    assertThat(report).hasStatusOk();
    assertThat(report).bodyJson().extractingPath("$.status").isEqualTo("ACSC");
    StubHttpServer.Received token = BANK.received("/token").getFirst();
    assertThat(token.body()).contains("grant_type=client_credentials").contains("rail%3Ainbound");
    StubHttpServer.Received sent =
        BANK.received("/internal/v1/rails/SEPA/credit-transfers").getFirst();
    assertThat(sent.header("Authorization")).isEqualTo("Bearer rail-token");
    String messageId = JsonPath.read(sent.body(), "$.messageId");
    assertThat(messageId).startsWith("SIM").hasSizeLessThanOrEqualTo(35);
    assertThat((String) JsonPath.read(sent.body(), "$.creditor.identifier"))
        .isEqualTo("ES8099990001450000000001");
    assertThat((Integer) JsonPath.read(sent.body(), "$.amount.amountMinor")).isEqualTo(125_050);
    assertThat((String) JsonPath.read(sent.body(), "$.debtor.name")).isEqualTo("Acme GmbH");
  }

  @Test
  void aGivenMessageIdIsSentAsItIsSoTestsCanReplayAMessage() throws Exception {
    mvc.post()
        .uri("/simulator/v1/rail/SEPA/incoming")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"messageId": "SIM-REPLAY-1", "creditorIdentifier": "ES8099990001450000000001",
             "creditorName": "Ana", "amountMinor": 1, "currency": "EUR", "debtorName": "Acme"}
            """)
        .exchange();

    String sent = BANK.received("/internal/v1/rails/SEPA/credit-transfers").getFirst().body();
    assertThat((String) JsonPath.read(sent, "$.messageId")).isEqualTo("SIM-REPLAY-1");
  }

  @Test
  void onlyKnownSchemesAndCompleteRequestsAreSent() {
    assertThat(
            mvc.post()
                .uri("/simulator/v1/rail/SEPA/incoming")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"creditorIdentifier": " ", "creditorName": "A", "amountMinor": 1,
                     "currency": "EUR", "debtorName": ""}
                    """))
        .hasStatus(422);
    assertThat(
            mvc.post()
                .uri("/simulator/v1/rail/SWIFT/incoming")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"creditorIdentifier": "X", "creditorName": "A", "amountMinor": 1,
                     "currency": "EUR", "debtorName": "B"}
                    """))
        .hasStatus(400);
    assertThat(BANK.received("/internal/v1/rails/SEPA/credit-transfers")).isEmpty();
  }
}
