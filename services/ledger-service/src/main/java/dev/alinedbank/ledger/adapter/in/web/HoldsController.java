package dev.alinedbank.ledger.adapter.in.web;

import dev.alinedbank.ledger.application.HoldOperations;
import dev.alinedbank.ledger.application.HoldOperations.CaptureHold;
import dev.alinedbank.ledger.application.HoldOperations.CaptureResult;
import dev.alinedbank.ledger.application.HoldOperations.HoldResult;
import dev.alinedbank.ledger.application.HoldOperations.PlaceHold;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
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
 * Holds over the internal API. Placing and capturing are idempotent by the key in the body;
 * releasing is idempotent by nature.
 */
@RestController
@RequestMapping("/internal/v1/holds")
class HoldsController {

  /** The use cases. */
  private final HoldOperations holds;

  /**
   * Creates the controller.
   *
   * @param holds the use cases
   */
  HoldsController(HoldOperations holds) {
    this.holds = holds;
  }

  /**
   * Places a hold.
   *
   * @param request the hold
   * @return 201 with its location when placed now; 200 when its key placed it earlier
   */
  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  ResponseEntity<HoldView> place(@Valid @RequestBody PlaceHoldRequest request) {
    HoldResult result =
        holds.place(
            new PlaceHold(
                request.idempotencyKey(),
                request.accountId(),
                request.amount().toMoney(),
                request.expiresAt(),
                request.externalRef()));
    HoldView view = HoldView.from(result.hold());
    if (result.replayed()) {
      return ResponseEntity.ok(view);
    }
    return ResponseEntity.created(URI.create("/internal/v1/holds/" + view.id())).body(view);
  }

  /**
   * Reads a hold.
   *
   * @param id its identifier
   * @return the hold
   */
  @GetMapping("/{id}")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  HoldView get(@PathVariable UUID id) {
    return HoldView.from(holds.find(id));
  }

  /**
   * Captures a hold.
   *
   * @param id the hold
   * @param request what to capture
   * @return 201 with the location of the capture transaction when captured now; 200 when the same
   *     request captured it earlier
   */
  @PostMapping("/{id}/capture")
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  ResponseEntity<CaptureView> capture(
      @PathVariable UUID id, @Valid @RequestBody CaptureRequest request) {
    CaptureResult result =
        holds.capture(
            id,
            new CaptureHold(
                request.idempotencyKey(),
                request.amount().toMoney(),
                request.counterpartyAccountId()));
    CaptureView view =
        new CaptureView(HoldView.from(result.hold()), TransactionView.from(result.transaction()));
    if (result.replayed()) {
      return ResponseEntity.ok(view);
    }
    return ResponseEntity.created(
            URI.create("/internal/v1/transactions/" + view.transaction().id()))
        .body(view);
  }

  /**
   * Releases a hold.
   *
   * @param id the hold
   * @return the hold as it ended
   */
  @PostMapping("/{id}/release")
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  HoldView release(@PathVariable UUID id) {
    return HoldView.from(holds.release(id));
  }

  /**
   * A hold to place.
   *
   * @param idempotencyKey a key derived from the cause, such as {@code card:{authorisation}:hold}
   * @param accountId the account whose available balance is reserved
   * @param amount the amount, in the account's currency
   * @param expiresAt when the hold expires unless resolved before
   * @param externalRef a reference outside the ledger, if any
   */
  record PlaceHoldRequest(
      @NotBlank @Size(max = 200) String idempotencyKey,
      @NotNull UUID accountId,
      @NotNull @Valid MoneyView amount,
      @NotNull Instant expiresAt,
      @Nullable @Size(max = 200) String externalRef) {}

  /**
   * A capture to make.
   *
   * @param idempotencyKey the key of the capture transaction
   * @param amount the amount to debit, at most the held amount
   * @param counterpartyAccountId the account credited
   */
  record CaptureRequest(
      @NotBlank @Size(max = 200) String idempotencyKey,
      @NotNull @Valid MoneyView amount,
      @NotNull UUID counterpartyAccountId) {}

  /**
   * A captured hold with its capture transaction.
   *
   * @param hold the hold
   * @param transaction the capture transaction
   */
  record CaptureView(HoldView hold, TransactionView transaction) {}
}
