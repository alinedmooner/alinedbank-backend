package dev.alinedbank.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * Other services read the chart of accounts with the {@code ledger:read} scope, and only with it.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ChartOfAccountsIT {

  @Autowired MockMvcTester mvc;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Test
  void listsTheSystemAccountsOfACurrencyWithTheirClass() {
    assertThat(
            mvc.get()
                .uri("/internal/v1/system-accounts?currency=MXN")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read"))))
        .hasStatusOk()
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.items.length()").isEqualTo(8);
          assertThat(body)
              .extractingPath("$.items[?(@.code=='MXN.NOSTRO')].accountClass")
              .asArray()
              .containsExactly("ASSET");
          assertThat(body)
              .extractingPath("$.items[?(@.code=='MXN.NOSTRO')].normalSide")
              .asArray()
              .containsExactly("DEBIT");
          assertThat(body)
              .extractingPath("$.items[?(@.code=='MXN.FEE_INCOME')].accountClass")
              .asArray()
              .containsExactly("INCOME");
          assertThat(body).extractingPath("$.items[0].currency").isEqualTo("MXN");
          assertThat(body).extractingPath("$.items[0].status").isEqualTo("OPEN");
        });
  }

  @Test
  void refusesCurrenciesTheBankDoesNotOperate() {
    assertThat(
            mvc.get()
                .uri("/internal/v1/system-accounts?currency=JPY")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read"))))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("unsupported_currency");
    assertThat(
            mvc.get()
                .uri("/internal/v1/system-accounts?currency=ABC")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read"))))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("unsupported_currency");
    assertThat(
            mvc.get()
                .uri("/internal/v1/system-accounts?currency=euro")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read"))))
        .hasStatus(400);
  }

  @Test
  void requiresTheLedgerReadScope() {
    assertThat(mvc.get().uri("/internal/v1/system-accounts?currency=EUR")).hasStatus(401);
    assertThat(
            mvc.get()
                .uri("/internal/v1/system-accounts?currency=EUR")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_accounts:read"))))
        .hasStatus(403)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("forbidden");
  }
}
