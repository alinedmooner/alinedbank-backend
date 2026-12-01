package dev.alinedbank.ledger.adapter.in.web;

import dev.alinedbank.ledger.application.JournalQueries;
import dev.alinedbank.ledger.application.Posting;
import dev.alinedbank.ledger.application.Posting.Leg;
import dev.alinedbank.ledger.application.Posting.PostingRequest;
import dev.alinedbank.ledger.application.Posting.PostingResult;
import dev.alinedbank.ledger.domain.Entry;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerFailures;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.money.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Journal transactions over the internal API. Posting is idempotent by the key in the body, which
 * the caller derives from the cause of the transaction, so this API needs no {@code
 * Idempotency-Key} header.
 */
@RestController
@RequestMapping("/internal/v1/transactions")
class TransactionsController {

  /** Posts transactions. */
  private final Posting posting;

  /** Reads them. */
  private final JournalQueries queries;

  /**
   * Creates the controller.
   *
   * @param posting posts transactions
   * @param queries reads them
   */
  TransactionsController(Posting posting, JournalQueries queries) {
    this.posting = posting;
    this.queries = queries;
  }

  /**
   * Posts a transaction.
   *
   * @param request the transaction
   * @return 201 with its location when recorded now; 200 when its key recorded it earlier
   */
  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  ResponseEntity<TransactionView> post(@Valid @RequestBody PostTransactionRequest request) {
    PostingResult result = posting.post(request.toPostingRequest());
    TransactionView view = TransactionView.from(result.transaction());
    if (result.replayed()) {
      return ResponseEntity.ok(view);
    }
    return ResponseEntity.created(URI.create("/internal/v1/transactions/" + view.id())).body(view);
  }

  /**
   * Reads a transaction.
   *
   * @param id its identifier
   * @return the transaction with its entries
   */
  @GetMapping("/{id}")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  TransactionView get(@PathVariable UUID id) {
    return TransactionView.from(queries.transaction(id));
  }

  /**
   * A transaction to post.
   *
   * @param idempotencyKey a key derived from the cause, such as {@code payment:{id}:capture}
   * @param type a transaction type other than {@code REVERSAL}
   * @param externalRef a reference outside the ledger, if any
   * @param entries two or more entries, debits and credits balanced per currency
   */
  record PostTransactionRequest(
      @NotBlank @Size(max = 200) String idempotencyKey,
      @NotBlank @Pattern(regexp = "[A-Z][A-Z_]*") String type,
      @Nullable @Size(max = 200) String externalRef,
      @NotNull @Size(min = 2, max = 100) List<@Valid @NotNull EntryRequest> entries) {

    /**
     * Converts to the use case's request.
     *
     * @return the posting request
     */
    PostingRequest toPostingRequest() {
      return new PostingRequest(
          idempotencyKey,
          type,
          externalRef,
          entries.stream()
              .map(entry -> new Leg(entry.accountId(), entry.side(), entry.amount().toMoney()))
              .toList());
    }
  }

  /**
   * One entry to post.
   *
   * @param accountId the ledger account
   * @param side {@code DEBIT} or {@code CREDIT}
   * @param amount a positive amount in the account's currency
   */
  record EntryRequest(
      @NotNull UUID accountId, @NotNull Side side, @NotNull @Valid MoneyView amount) {}

  /**
   * An amount, as in the front-end's money convention.
   *
   * @param amountMinor minor units of the currency
   * @param currency ISO 4217 alphabetic code
   */
  record MoneyView(long amountMinor, @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {

    /**
     * Converts to money.
     *
     * @return the amount
     * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting} for a currency
     *     that does not exist
     */
    Money toMoney() {
      try {
        return Money.of(amountMinor, Currency.getInstance(currency));
      } catch (IllegalArgumentException unknown) {
        throw LedgerFailures.invalidPosting("Unknown currency " + currency);
      }
    }

    /**
     * Maps money.
     *
     * @param money the amount
     * @return its view
     */
    static MoneyView from(Money money) {
      return new MoneyView(money.amountMinor(), money.currency().getCurrencyCode());
    }
  }

  /**
   * A recorded transaction.
   *
   * @param id its identifier
   * @param idempotencyKey the key it was recorded under
   * @param type its type
   * @param effectiveAt when it takes effect
   * @param externalRef its reference outside the ledger, if any
   * @param reversesTransactionId the transaction it reverses, if it is a reversal
   * @param entries its entries, in line order
   */
  record TransactionView(
      UUID id,
      String idempotencyKey,
      String type,
      Instant effectiveAt,
      @Nullable String externalRef,
      @Nullable UUID reversesTransactionId,
      List<EntryView> entries) {

    /**
     * Maps a transaction.
     *
     * @param transaction the transaction
     * @return its view
     */
    static TransactionView from(JournalTransaction transaction) {
      return new TransactionView(
          transaction.id(),
          transaction.idempotencyKey(),
          transaction.type(),
          transaction.effectiveAt(),
          transaction.externalRef(),
          transaction.reversesTransactionId(),
          transaction.entries().stream().map(EntryView::from).toList());
    }
  }

  /**
   * A recorded entry.
   *
   * @param lineNumber its position, from 1
   * @param accountId the ledger account
   * @param side {@code DEBIT} or {@code CREDIT}
   * @param amount the amount
   */
  record EntryView(int lineNumber, UUID accountId, Side side, MoneyView amount) {

    /**
     * Maps an entry.
     *
     * @param entry the entry
     * @return its view
     */
    static EntryView from(Entry entry) {
      return new EntryView(
          entry.lineNumber(), entry.accountId(), entry.side(), MoneyView.from(entry.amount()));
    }
  }
}
