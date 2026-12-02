package dev.alinedbank.payment.adapter.out.codes;

import dev.alinedbank.payment.application.OneTimeCodeSender;
import dev.alinedbank.platform.money.Money;
import java.math.BigDecimal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Sends one-time codes through an SMS gateway. The text names the amount and the payee, as dynamic
 * linking requires the customer to see what they confirm. The recipient is the customer's id, as
 * customers have no phone numbers on file.
 */
public class HttpOneTimeCodeSender implements OneTimeCodeSender {

  /** Where failed sends are logged. */
  private static final Logger LOG = LoggerFactory.getLogger(HttpOneTimeCodeSender.class);

  /** The gateway. */
  private final RestClient client;

  /**
   * Creates the sender.
   *
   * @param client a client with the gateway's base URL
   */
  public HttpOneTimeCodeSender(RestClient client) {
    this.client = client;
  }

  @Override
  public void send(UUID customer, String code, Money amount, String payeeName) {
    BigDecimal decimal = amount.toDecimal();
    String text =
        "AlinedBank: %s confirms %s %s to %s. Never share it."
            .formatted(
                code, decimal.toPlainString(), amount.currency().getCurrencyCode(), payeeName);
    try {
      client
          .post()
          .uri("/simulator/v1/sms")
          .contentType(MediaType.APPLICATION_JSON)
          .body(new Sms(customer.toString(), text))
          .retrieve()
          .toBodilessEntity();
    } catch (RestClientException failure) {
      LOG.warn("The one-time code for customer {} was not sent", customer, failure);
    }
  }

  /**
   * The gateway's request.
   *
   * @param recipient who receives it
   * @param text the message
   */
  record Sms(String recipient, String text) {}
}
