package dev.alinedbank.payment.adapter.out.codes;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import dev.alinedbank.platform.money.Money;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * The one-time code goes to the customer's phone (locally, the simulators' SMS inbox) with the
 * amount and payee it confirms. A gateway that fails does not fail the payment.
 */
class HttpOneTimeCodeSenderTest {

  private final RestClient.Builder builder = RestClient.builder().baseUrl("http://sms.test");
  private final MockRestServiceServer sms = MockRestServiceServer.bindTo(builder).build();
  private final HttpOneTimeCodeSender sender = new HttpOneTimeCodeSender(builder.build());

  @Test
  void sendsTheCodeWithTheAmountAndPayeeItConfirms() {
    UUID customer = UUID.randomUUID();
    sms.expect(requestTo("http://sms.test/simulator/v1/sms"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(
            content()
                .json(
                    """
                    {"recipient": "%s",
                     "text": "AlinedBank: 042517 confirms 25.00 EUR to Luis Demo. Never share it."}
                    """
                        .formatted(customer)))
        .andRespond(withSuccess());

    sender.send(customer, "042517", Money.of(2_500, "EUR"), "Luis Demo");
    sms.verify();
  }

  @Test
  void aGatewayThatFailsDoesNotFailThePayment() {
    sms.expect(requestTo("http://sms.test/simulator/v1/sms")).andRespond(withServerError());

    assertThatCode(() -> sender.send(UUID.randomUUID(), "042517", Money.of(1, "MXN"), "Luis Demo"))
        .doesNotThrowAnyException();
  }
}
