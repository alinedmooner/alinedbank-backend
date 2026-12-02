package dev.alinedbank.simulators;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The SMS gateway simulator: the bank sends text messages, such as one-time codes, and developers
 * and end-to-end tests read each recipient's latest messages, newest first.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SmsInboxIT {

  @Autowired MockMvcTester mvc;

  @Test
  void messagesAreKeptPerRecipientNewestFirst() {
    String ana = UUID.randomUUID().toString();
    send(ana, "AlinedBank: 111111 confirms 1.00 EUR to Luis.");
    send(ana, "AlinedBank: 222222 confirms 2.00 EUR to Luis.");
    send(UUID.randomUUID().toString(), "For someone else");

    assertThat(mvc.get().uri("/simulator/v1/sms?recipient=" + ana))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.items[*].text")
        .isEqualTo(
            List.of(
                "AlinedBank: 222222 confirms 2.00 EUR to Luis.",
                "AlinedBank: 111111 confirms 1.00 EUR to Luis."));
    assertThat(mvc.get().uri("/simulator/v1/sms?recipient=nobody"))
        .bodyJson()
        .extractingPath("$.items")
        .asArray()
        .isEmpty();
  }

  @Test
  void withoutARecipientTheLatestMessagesOfEveryoneAreListed() {
    String luis = UUID.randomUUID().toString();
    String marta = UUID.randomUUID().toString();
    send(luis, "First for Luis");
    send(marta, "Then for Marta");

    MvcTestResult everyone = mvc.get().uri("/simulator/v1/sms").exchange();
    assertThat(everyone).hasStatusOk();
    assertThat(everyone)
        .bodyJson()
        .extractingPath("$.items[0:2].recipient")
        .isEqualTo(List.of(marta, luis));
    assertThat(everyone)
        .bodyJson()
        .extractingPath("$.items[0:2].text")
        .isEqualTo(List.of("Then for Marta", "First for Luis"));
  }

  @Test
  void aMessageNeedsARecipientAndText() {
    assertThat(
            mvc.post()
                .uri("/simulator/v1/sms")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"recipient\": \"\", \"text\": \"x\"}"))
        .hasStatus(422);
  }

  private void send(String recipient, String text) {
    assertThat(
            mvc.post()
                .uri("/simulator/v1/sms")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"recipient\": \"%s\", \"text\": \"%s\"}".formatted(recipient, text)))
        .hasStatus(202);
  }
}
