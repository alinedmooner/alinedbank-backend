package dev.alinedbank.payment.domain;

import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Decides whether an incoming transfer is credited. A refusal carries the ISO 20022 external status
 * reason the rail is told:
 *
 * <ul>
 *   <li>{@code AM12}: the amount is not positive;
 *   <li>{@code AM03}: the currency is not the scheme's or the account's;
 *   <li>{@code AC01}: no account has that number;
 *   <li>{@code AC04}: the account is closed.
 * </ul>
 *
 * <p>A blocked account still receives money: blocking stops money leaving, not arriving.
 */
public final class InboundDecision {

  /** Not instantiable. */
  private InboundDecision() {}

  /**
   * Decides.
   *
   * @param transfer the incoming transfer
   * @param account the account its number names, or {@code null} if none
   * @return the reason to reject it, or empty to credit it
   */
  public static Optional<String> reasonToReject(
      InboundTransfer transfer, @Nullable CreditedAccount account) {
    if (!transfer.amount().isPositive()) {
      return Optional.of("AM12");
    }
    if (!transfer.amount().currency().equals(transfer.scheme().currency())) {
      return Optional.of("AM03");
    }
    if (account == null) {
      return Optional.of("AC01");
    }
    if (!account.currency().equals(transfer.amount().currency())) {
      return Optional.of("AM03");
    }
    if ("CLOSED".equals(account.status())) {
      return Optional.of("AC04");
    }
    return Optional.empty();
  }
}
