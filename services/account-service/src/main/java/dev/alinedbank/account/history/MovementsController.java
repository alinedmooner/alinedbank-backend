package dev.alinedbank.account.history;

import dev.alinedbank.account.history.MovementRepository.Position;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.security.CurrentPrincipal;
import dev.alinedbank.platform.web.pagination.Cursor;
import dev.alinedbank.platform.web.pagination.CursorPage;
import dev.alinedbank.platform.web.pagination.PageQuery;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/accounts/{accountId}/transactions}, as the front-end's {@code
 * listTransactions} describes it: the account's movements newest first, a cursor page at a time.
 */
@RestController
@Validated
class MovementsController {

  /** Reads movements. */
  private final MovementQueries queries;

  /**
   * Creates the controller.
   *
   * @param queries reads movements
   */
  MovementsController(MovementQueries queries) {
    this.queries = queries;
  }

  /**
   * Lists the caller's movements on one of their accounts.
   *
   * @param caller the customer
   * @param accountId the account
   * @param page the cursor and page size
   * @param from the earliest booking date, inclusive, in the account's time zone
   * @param to the latest booking date, inclusive
   * @param direction only money in or out
   * @param q text in the description or the reference
   * @return a page of movements
   */
  @GetMapping("/api/v1/accounts/{accountId}/transactions")
  CursorPage<TransactionView> list(
      CurrentPrincipal caller,
      @PathVariable UUID accountId,
      PageQuery page,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          @Nullable LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          @Nullable LocalDate to,
      @RequestParam(required = false) @Nullable Direction direction,
      @RequestParam(required = false) @Size(max = 100) @Nullable String q) {
    Cursor cursor = page.cursor();
    List<TransactionView> rows =
        queries
            .page(
                UUID.fromString(caller.requireCustomerId()),
                accountId,
                new MovementFilter(from, to, direction, q),
                cursor == null ? null : position(cursor),
                page.rowsToFetch())
            .stream()
            .map(TransactionView::of)
            .toList();
    return CursorPage.of(
        rows,
        page.limit(),
        row ->
            List.of(
                row.bookedAt().toString(),
                row.transactionId().toString(),
                String.valueOf(row.lineNumber())));
  }

  /**
   * Reads a position from a cursor this endpoint made.
   *
   * @param cursor the cursor
   * @return the position
   * @throws DomainException {@code invalid_cursor} for any other cursor
   */
  private static Position position(Cursor cursor) {
    try {
      List<String> parts = cursor.parts();
      if (parts.size() != 3) {
        throw new IllegalArgumentException("Three parts expected");
      }
      return new Position(
          Instant.parse(parts.get(0)),
          UUID.fromString(parts.get(1)),
          Integer.parseInt(parts.get(2)));
    } catch (IllegalArgumentException | DateTimeParseException malformed) {
      throw new DomainException(
          ErrorCategory.BAD_REQUEST, "invalid_cursor", "The cursor is not valid for this list");
    }
  }
}
