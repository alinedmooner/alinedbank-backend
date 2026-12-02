package dev.alinedbank.account.history;

import dev.alinedbank.account.accounts.AccountQueries;
import dev.alinedbank.account.history.MovementRepository.Position;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** Reads a customer's movements, only on their own accounts. */
@Service
public class MovementQueries {

  /** The accounts, for their owner. */
  private final AccountQueries accounts;

  /** Movements. */
  private final MovementRepository movements;

  /**
   * Creates the queries.
   *
   * @param accounts the accounts, for their owner
   * @param movements movements
   */
  MovementQueries(AccountQueries accounts, MovementRepository movements) {
    this.accounts = accounts;
    this.movements = movements;
  }

  /**
   * Lists a page of an account's movements, newest first.
   *
   * @param customerRef the customer asking
   * @param accountId the account
   * @param filter which movements
   * @param after where the previous page ended, or {@code null}
   * @param limit the most to return
   * @return the movements
   * @throws DomainException {@code account_not_found} if the account does not exist or another
   *     customer holds it
   */
  List<MovementView> page(
      UUID customerRef,
      UUID accountId,
      MovementFilter filter,
      @Nullable Position after,
      int limit) {
    boolean owned;
    try {
      owned = accounts.account(accountId).customerRef().equals(customerRef);
    } catch (DomainException missing) {
      owned = false;
    }
    if (!owned) {
      throw new DomainException(
          ErrorCategory.NOT_FOUND, "account_not_found", "There is no such account", accountId);
    }
    return movements.page(accountId, filter, after, limit);
  }
}
