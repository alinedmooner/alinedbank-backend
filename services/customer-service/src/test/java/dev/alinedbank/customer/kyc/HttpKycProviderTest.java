package dev.alinedbank.customer.kyc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import dev.alinedbank.customer.kyc.KycProvider.ProviderSession;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * The KYC provider over HTTP: a verification session per customer; a failing provider is
 * unavailable.
 */
class HttpKycProviderTest {

  private final RestClient.Builder builder = RestClient.builder().baseUrl("http://kyc.test");
  private final MockRestServiceServer kyc = MockRestServiceServer.bindTo(builder).build();
  private final HttpKycProvider provider = new HttpKycProvider(builder.build());

  @Test
  void startsASessionForTheCustomersDetails() {
    UUID customer = UUID.randomUUID();
    kyc.expect(requestTo("http://kyc.test/simulator/v1/kyc/sessions"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(jsonPath("$.reference").value(customer.toString()))
        .andExpect(jsonPath("$.lastName").value("Demo"))
        .andExpect(jsonPath("$.taxId").value("12345678Z"))
        .andRespond(
            withSuccess(
                "{\"sessionId\": \"kyc-1\", \"providerUrl\": \"https://kyc.test/capture/kyc-1\"}",
                MediaType.APPLICATION_JSON));

    assertThat(
            provider.startVerification(
                customer,
                new KycProvider.Applicant(
                    "Ana", "Demo", LocalDate.of(1990, 5, 17), "12345678Z", "ES")))
        .isEqualTo(new ProviderSession("kyc-1", "https://kyc.test/capture/kyc-1"));
  }

  @Test
  void aFailingProviderIsUnavailable() {
    kyc.expect(requestTo("http://kyc.test/simulator/v1/kyc/sessions"))
        .andRespond(withServerError());

    assertThatThrownBy(() ->
            provider.startVerification(
                UUID.randomUUID(),
                new KycProvider.Applicant(
                    "Ana", "Demo", LocalDate.of(1990, 5, 17), "12345678Z", "ES")))
        .hasFieldOrPropertyWithValue("code", "kyc_unavailable");
  }
}
