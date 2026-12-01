package dev.alinedbank.ledger.adapter.in.web;

import dev.alinedbank.ledger.application.JournalQueries;
import dev.alinedbank.ledger.application.Posting;
import dev.alinedbank.ledger.application.Posting.Leg;
import dev.alinedbank.ledger.application.Posting.PostingRequest;
import dev.alinedbank.ledger.application.Posting.PostingResult;
import dev.alinedbank.ledger.application.Reversals;
import dev.alinedbank.ledger.domain.Side;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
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

  /** Reverses them. */
  private final Reversals reversals;

  /**
   * Creates the controller.
   *
   * @param posting posts transactions
   * @param queries reads them
   * @param reversals reverses them
   */
  TransactionsController(Posting posting, JournalQueries queries, Reversals reversals) {
    this.posting = posting;
    this.queries = queries;
    this.reversals = reversals;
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
    return respond(posting.post(request.toPostingRequest()));
  }

  /**
   * Answers with a recorded transaction.
   *
   * @param result the transaction, and whether it was recorded earlier
   * @return 201 with its location when recorded now; 200 when recorded earlier
   */
  private static ResponseEntity<TransactionView> respond(PostingResult result) {
    TransactionView view = TransactionView.from(result.transaction());
    if (result.replayed()) {
      return ResponseEntity.ok(view);
    }
    return ResponseEntity.created(URI.create("/internal/v1/transactions/" + view.id())).body(view);
  }

  /**
   * Reverses a transaction.
   *
   * @param id the transaction to reverse
   * @param request the reversal's key
   * @return 201 with the reversal's location when recorded now; 200 when its key recorded it
   *     earlier
   */
  @PostMapping("/{id}/reversal")
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  ResponseEntity<TransactionView> reverse(
      @PathVariable UUID id, @Valid @RequestBody ReversalRequest request) {
    return respond(reversals.reverse(id, request.idempotencyKey()));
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
   * @param type a transaction type other than {@code REVERSAL} and {@code HOLD_CAPTURE}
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
   * A reversal to record.
   *
   * @param idempotencyKey the reversal's key, derived from its cause
   */
  record ReversalRequest(@NotBlank @Size(max = 200) String idempotencyKey) {}

  /**
   * One entry to post.
   *
   * @param accountId the ledger account
   * @param side {@code DEBIT} or {@code CREDIT}
   * @param amount a positive amount in the account's currency
   */
  record EntryRequest(
      @NotNull UUID accountId, @NotNull Side side, @NotNull @Valid MoneyView amount) {}
}
