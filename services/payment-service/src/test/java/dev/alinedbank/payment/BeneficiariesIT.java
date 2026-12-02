package dev.alinedbank.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * A customer's saved beneficiaries: listed by name, saved once per account number in its wire
 * format, deleted by their owner only.
 */
class BeneficiariesIT extends PaymentIntegrationTest {

  @Autowired MockMvcTester mvc;

  @Test
  void aCustomerSavesListsAndDeletesBeneficiaries() throws Exception {
    UUID ana = UUID.randomUUID();
    assertThat(list(ana)).bodyJson().extractingPath("$.items").asArray().isEmpty();

    MvcTestResult luis =
        save(
            ana,
            "{\"name\": \"Luis Demo\", \"identifier\": {\"kind\": \"IBAN\","
                + " \"value\": \"es91 2100 0418 4502 0005 1332\"}}");
    assertThat(luis).hasStatus(201);
    assertThat(luis).bodyJson().extractingPath("$.identifier.kind").isEqualTo("IBAN");
    assertThat(luis)
        .bodyJson()
        .extractingPath("$.identifier.value")
        .isEqualTo("ES9121000418450200051332");
    assertThat(luis).bodyJson().extractingPath("$.verifiedName").isNull();
    assertThat(
            save(
                ana,
                "{\"name\": \"Carmen\", \"identifier\": {\"kind\": \"CLABE\","
                    + " \"value\": \"032180000118359719\"}}"))
        .hasStatus(201);

    assertThat(list(ana))
        .bodyJson()
        .extractingPath("$.items[*].name")
        .isEqualTo(List.of("Carmen", "Luis Demo"));

    String id = JsonPath.read(luis.getResponse().getContentAsString(), "$.id");
    assertThat(mvc.delete().uri("/api/v1/beneficiaries/" + id).with(customer(ana))).hasStatus(204);
    assertThat(mvc.delete().uri("/api/v1/beneficiaries/" + id).with(customer(ana)))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("beneficiary_not_found");
    assertThat(list(ana)).bodyJson().extractingPath("$.items[*].name").isEqualTo(List.of("Carmen"));
  }

  @Test
  void anAccountIsSavedOnceAndMustBeValid() {
    UUID ana = UUID.randomUUID();
    String luis =
        "{\"name\": \"Luis\", \"identifier\": {\"kind\": \"IBAN\","
            + " \"value\": \"ES9121000418450200051332\"}}";
    assertThat(save(ana, luis)).hasStatus(201);
    assertThat(save(ana, luis))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("beneficiary_exists");
    assertThat(save(UUID.randomUUID(), luis)).hasStatus(201);

    assertThat(
            save(
                ana,
                "{\"name\": \"X\", \"identifier\": {\"kind\": \"IBAN\","
                    + " \"value\": \"ES9121000418450200051333\"}}"))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("invalid_account_identifier");
    assertThat(
            save(
                ana,
                "{\"name\": \"X\", \"identifier\": {\"kind\": \"CLABE\","
                    + " \"value\": \"ES9121000418450200051332\"}}"))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("invalid_account_identifier");
    assertThat(save(ana, "{\"name\": \"\", \"identifier\": null}")).hasStatus(422);
  }

  @Test
  void onlyTheOwnerDeletesAndOnlyCustomersCallIn() throws Exception {
    UUID ana = UUID.randomUUID();
    MvcTestResult saved =
        save(
            ana,
            "{\"name\": \"Luis\", \"identifier\": {\"kind\": \"IBAN\","
                + " \"value\": \"ES9121000418450200051332\"}}");
    String id = JsonPath.read(saved.getResponse().getContentAsString(), "$.id");

    assertThat(mvc.delete().uri("/api/v1/beneficiaries/" + id).with(customer(UUID.randomUUID())))
        .hasStatus(404);
    assertThat(mvc.delete().uri("/api/v1/beneficiaries/not-a-uuid").with(customer(ana)))
        .hasStatus(404);
    assertThat(
            mvc.get()
                .uri("/api/v1/beneficiaries")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read"))))
        .hasStatus(403);
  }

  @Test
  void anInvalidNumberPointsAtItsField() {
    MvcTestResult invalid =
        save(
            UUID.randomUUID(),
            "{\"name\": \"X\", \"identifier\": {\"kind\": \"IBAN\","
                + " \"value\": \"ES9121000418450200051333\"}}");

    assertThat(invalid).bodyJson().extractingPath("$.title").isEqualTo("Check the account number");
    assertThat(invalid)
        .bodyJson()
        .extractingPath("$.errors[0].field")
        .isEqualTo("identifier.value");
    assertThat(invalid)
        .bodyJson()
        .extractingPath("$.errors[0].code")
        .isEqualTo("invalid_account_identifier");
  }

  private MvcTestResult list(UUID customer) {
    return mvc.get().uri("/api/v1/beneficiaries").with(customer(customer)).exchange();
  }

  private MvcTestResult save(UUID customer, String body) {
    return mvc.post()
        .uri("/api/v1/beneficiaries")
        .with(customer(customer))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)
        .exchange();
  }

  static RequestPostProcessor customer(UUID customer) {
    return jwt()
        .jwt(token -> token.subject(customer.toString()).claim("customer_id", customer.toString()));
  }
}
