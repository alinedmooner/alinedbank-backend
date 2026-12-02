package dev.alinedbank.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.payment.domain.CreditedAccount;
import dev.alinedbank.payment.domain.InboundTransfer;
import dev.alinedbank.payment.domain.Receipt;
import dev.alinedbank.payment.domain.Scheme;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Receiving a credit transfer: a known account is credited through the ledger with a key derived
 * from the message, so the rail's retries never credit twice; a refusal is stored with its reason;
 * a repeated message gets the first receipt; and when the ledger does not answer, nothing is stored
 * so the rail's retry decides again.
 */
class InboundTransfersTest {

  private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");
  private static final Currency EUR = Currency.getInstance("EUR");

  private final CreditedAccount ana =
      new CreditedAccount(UUID.randomUUID(), UUID.randomUUID(), EUR, "ACTIVE");
  private final Map<String, CreditedAccount> directory =
      new HashMap<>(Map.of("ES8099990001450000000001", ana));
  private final Map<String, Receipt> stored = new HashMap<>();
  private final List<String> postings = new ArrayList<>();
  private boolean ledgerDown;

  private final InboundTransfers transfers =
      new InboundTransfers(
          new InboundTransferStore() {
            @Override
            public Optional<Receipt> find(Scheme scheme, String messageId) {
              return Optional.ofNullable(stored.get(scheme + ":" + messageId));
            }

            @Override
            public boolean save(Receipt receipt) {
              String key = receipt.transfer().scheme() + ":" + receipt.transfer().messageId();
              return stored.putIfAbsent(key, receipt) == null;
            }
          },
          identifier -> Optional.ofNullable(directory.get(identifier)),
          (key, currency, creditTo, amount, externalRef) -> {
            if (ledgerDown) {
              throw new DomainException(ErrorCategory.UNAVAILABLE, "ledger_unavailable", "down");
            }
            postings.add(key + " " + creditTo + " " + amount + " " + externalRef);
            return UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
          },
          Clock.fixed(NOW, ZoneOffset.UTC));

  @Test
  void aKnownAccountIsCreditedThroughTheLedgerOnce() {
    Receipt receipt = transfers.receive(transfer("msg-1", "ES8099990001450000000001", 125_050));

    assertThat(receipt.accepted()).isTrue();
    assertThat(receipt.accountId()).isEqualTo(ana.accountId());
    assertThat(receipt.receivedAt()).isEqualTo(NOW);
    assertThat(postings)
        .containsExactly(
            "rail:sepa:msg-1 " + ana.ledgerAccountId() + " " + Money.of(125_050, EUR) + " msg-1");

    assertThat(transfers.receive(transfer("msg-1", "ES8099990001450000000001", 125_050)))
        .isEqualTo(receipt);
    assertThat(postings).hasSize(1);
  }

  @Test
  void aRefusalIsStoredWithItsReasonAndNothingIsPosted() {
    Receipt receipt = transfers.receive(transfer("msg-2", "ES0000000000000000000000", 100));

    assertThat(receipt.accepted()).isFalse();
    assertThat(receipt.reasonCode()).isEqualTo("AC01");
    assertThat(postings).isEmpty();
    assertThat(stored).hasSize(1);
  }

  @Test
  void withoutTheLedgerNothingIsDecided() {
    ledgerDown = true;

    assertThatThrownBy(() -> transfers.receive(transfer("msg-3", "ES8099990001450000000001", 100)))
        .hasFieldOrPropertyWithValue("code", "ledger_unavailable");
    assertThat(stored).isEmpty();
  }

  @Test
  void aConcurrentDeliveryOfTheSameMessageGetsTheStoredReceipt() {
    Receipt theirs = transfers.receive(transfer("msg-4", "ES8099990001450000000001", 100));
    stored.clear();
    InboundTransfers racing =
        new InboundTransfers(
            new InboundTransferStore() {
              @Override
              public Optional<Receipt> find(Scheme scheme, String messageId) {
                return stored.isEmpty() ? Optional.empty() : Optional.of(theirs);
              }

              @Override
              public boolean save(Receipt receipt) {
                stored.put("x", theirs);
                return false;
              }
            },
            identifier -> Optional.of(ana),
            (key, currency, creditTo, amount, externalRef) -> UUID.randomUUID(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    assertThat(racing.receive(transfer("msg-4", "ES8099990001450000000001", 100)))
        .isEqualTo(theirs);
  }

  private static InboundTransfer transfer(String messageId, String creditor, long amount) {
    return new InboundTransfer(
        messageId, Scheme.SEPA, creditor, Money.of(amount, EUR), "Acme SL", null, "Invoice 7");
  }
}
