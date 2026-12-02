package dev.alinedbank.account;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.jayway.jsonpath.JsonPath;
import dev.alinedbank.platform.money.Clabe;
import dev.alinedbank.platform.money.Iban;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Accounts end to end. A service with {@code accounts:open} opens an account for a customer: it
 * gets an IBAN in Spain or a CLABE in Mexico and a ledger account, once per Idempotency-Key. A
 * customer then reads only their own accounts, with balances from the ledger and totals per
 * currency; anyone else's account does not exist for them.
 */
class AccountsIT extends AccountIntegrationTest {

  @Autowired MockMvcTester mvc;
  @Autowired FakeLedger ledger;

  @Test
  void aSpanishAccountIsOpenedOncePerIdempotencyKey() throws Exception {
    UUID customer = UUID.randomUUID();
    UUID key = UUID.randomUUID();

    MvcTestResult opened = open(customer, "ES_CURRENT", key);

    assertThat(opened).hasStatus(201);
    String id = idOf(opened);
    assertThat(opened).bodyJson().extractingPath("$.customerId").isEqualTo(customer.toString());
    assertThat(opened).bodyJson().extractingPath("$.currency").isEqualTo("EUR");
    assertThat(opened).bodyJson().extractingPath("$.type").isEqualTo("CURRENT");
    assertThat(opened).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
    assertThat(opened).bodyJson().extractingPath("$.identifier.kind").isEqualTo("IBAN");
    String iban = JsonPath.read(opened.getResponse().getContentAsString(), "$.identifier.value");
    assertThat(Iban.isValid(iban)).isTrue();
    assertThat(iban).startsWith("ES");
    assertThat(ledger.openings()).contains(UUID.fromString(id));

    MvcTestResult repeated = open(customer, "ES_CURRENT", key);

    assertThat(repeated).hasStatus(201);
    assertThat(idOf(repeated)).isEqualTo(id);
    assertThat(ledger.openings().stream().filter(UUID.fromString(id)::equals)).hasSize(1);
  }

  @Test
  void aMexicanAccountGetsAClabe() throws Exception {
    MvcTestResult opened = open(UUID.randomUUID(), "MX_SAVINGS", UUID.randomUUID());

    assertThat(opened).hasStatus(201);
    assertThat(opened).bodyJson().extractingPath("$.identifier.kind").isEqualTo("CLABE");
    assertThat(opened).bodyJson().extractingPath("$.currency").isEqualTo("MXN");
    assertThat(opened).bodyJson().extractingPath("$.type").isEqualTo("SAVINGS");
    String clabe = JsonPath.read(opened.getResponse().getContentAsString(), "$.identifier.value");
    assertThat(Clabe.isValid(clabe)).isTrue();
  }

  @Test
  void openingNeedsAKnownProductAndTheAccountsOpenScope() {
    assertThat(open(UUID.randomUUID(), "ES_GOLD", UUID.randomUUID()))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("unknown_product");
    assertThat(
            mvc.post()
                .uri("/internal/v1/accounts")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_accounts:read")))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), "ES_CURRENT")))
        .hasStatus(403);
  }

  @Test
  void aCustomerListsOnlyTheirAccountsWithBalancesAndTotalsPerCurrency() throws Exception {
    UUID ana = UUID.randomUUID();
    UUID current = UUID.fromString(idOf(open(ana, "ES_CURRENT", UUID.randomUUID())));
    UUID savings = UUID.fromString(idOf(open(ana, "ES_SAVINGS", UUID.randomUUID())));
    UUID pesos = UUID.fromString(idOf(open(ana, "MX_CURRENT", UUID.randomUUID())));
    UUID other = UUID.fromString(idOf(open(UUID.randomUUID(), "ES_CURRENT", UUID.randomUUID())));
    ledger.setBalance(current, 10_000, 9_000, 0);
    ledger.setBalance(savings, 5_000, 5_000, 0);
    ledger.setBalance(pesos, 2_000, 1_500, 0);

    MvcTestResult listed = asCustomer(ana, "/api/v1/accounts");

    assertThat(listed).hasStatusOk();
    List<String> ids = JsonPath.read(listed.getResponse().getContentAsString(), "$.items[*].id");
    assertThat(ids)
        .containsExactlyInAnyOrder(current.toString(), savings.toString(), pesos.toString())
        .doesNotContain(other.toString());
    assertThat(listed)
        .bodyJson()
        .extractingPath("$.items[?(@.id == '" + current + "')].balances.available.amountMinor")
        .asArray()
        .containsExactly(9_000);
    assertThat(listed)
        .bodyJson()
        .extractingPath("$.totals[?(@.currency == 'EUR')].ledger.amountMinor")
        .asArray()
        .containsExactly(15_000);
    assertThat(listed)
        .bodyJson()
        .extractingPath("$.totals[?(@.currency == 'MXN')].available.amountMinor")
        .asArray()
        .containsExactly(1_500);
  }

  @Test
  void anotherCustomersAccountDoesNotExist() throws Exception {
    UUID ana = UUID.randomUUID();
    UUID own = UUID.fromString(idOf(open(ana, "ES_CURRENT", UUID.randomUUID())));
    UUID other = UUID.fromString(idOf(open(UUID.randomUUID(), "ES_CURRENT", UUID.randomUUID())));
    ledger.setBalance(own, 100, 600, 500);

    MvcTestResult details = asCustomer(ana, "/api/v1/accounts/" + own);

    assertThat(details).hasStatusOk();
    assertThat(details).bodyJson().extractingPath("$.productName").isEqualTo("Current account");
    assertThat(details).bodyJson().extractingPath("$.name").isEqualTo("Current account");
    assertThat(details).bodyJson().extractingPath("$.overdraftLimit.amountMinor").isEqualTo(500);
    assertThat(details).bodyJson().extractingPath("$.openedOn").isNotNull();
    assertThat(asCustomer(ana, "/api/v1/accounts/" + other))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("account_not_found");
    assertThat(asCustomer(ana, "/api/v1/accounts/" + UUID.randomUUID())).hasStatus(404);
  }

  @Test
  void balancesNeedTheLedger() {
    UUID ana = UUID.randomUUID();
    open(ana, "ES_CURRENT", UUID.randomUUID());
    ledger.setDown(true);
    try {
      assertThat(asCustomer(ana, "/api/v1/accounts"))
          .hasStatus(503)
          .bodyJson()
          .extractingPath("$.code")
          .isEqualTo("ledger_unavailable");
    } finally {
      ledger.setDown(false);
    }
  }

  @Test
  void otherServicesFindAnAccountByItsNumber() throws Exception {
    MvcTestResult opened = open(UUID.randomUUID(), "ES_CURRENT", UUID.randomUUID());
    String iban = JsonPath.read(opened.getResponse().getContentAsString(), "$.identifier.value");
    String spaced = iban.replaceAll("(.{4})", "$1 ").trim().toLowerCase(java.util.Locale.ROOT);

    MvcTestResult found = byNumber(spaced);

    assertThat(found).hasStatusOk();
    assertThat(found).bodyJson().extractingPath("$.id").isEqualTo(idOf(opened));
    assertThat(found).bodyJson().extractingPath("$.ledgerAccountId").isNotNull();
    assertThat(byNumber("ES0000000000000000000000"))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("account_not_found");
  }

  @Test
  void readingNeedsACustomer() {
    assertThat(
            mvc.get()
                .uri("/api/v1/accounts")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_accounts:read"))))
        .hasStatus(403)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("customer_required");
    assertThat(mvc.get().uri("/api/v1/accounts")).hasStatus(401);
  }

  private MvcTestResult open(UUID customer, String product, UUID idempotencyKey) {
    return mvc.post()
        .uri("/internal/v1/accounts")
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_accounts:open")))
        .header("Idempotency-Key", idempotencyKey.toString())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body(customer, product))
        .exchange();
  }

  private MvcTestResult byNumber(String identifier) {
    return mvc.get()
        .uri("/internal/v1/accounts")
        .param("identifier", identifier)
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_accounts:read")))
        .exchange();
  }

  private static String body(UUID customer, String product) {
    return """
    {"customerId": "%s", "productCode": "%s"}
    """
        .formatted(customer, product);
  }

  private MvcTestResult asCustomer(UUID customer, String uri) {
    return mvc.get()
        .uri(uri)
        .with(jwt().jwt(token -> token.claim("customer_id", customer.toString())))
        .exchange();
  }

  private static String idOf(MvcTestResult created) throws Exception {
    return requireNonNull(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
  }
}
