package dev.alinedbank.payment.application;

import dev.alinedbank.payment.domain.AccountIdentifiers;
import dev.alinedbank.payment.domain.CreditedAccount;
import dev.alinedbank.payment.domain.OneTimeCodes;
import dev.alinedbank.payment.domain.OutgoingPayment;
import dev.alinedbank.payment.domain.OwnedAccount;
import dev.alinedbank.payment.domain.PaymentFailures;
import dev.alinedbank.payment.domain.PaymentRecord;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.AccountIdentifier;
import dev.alinedbank.platform.money.Money;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Payments a customer orders to another AlinedBank customer.
 *
 * <ol>
 *   <li>Ordering checks the accounts and the amount, holds the funds in the ledger, keeps the
 *       payment {@code PENDING_AUTHORISATION} and sends a one-time code bound to amount and payee.
 *   <li>The right code makes it {@code VALIDATED}, captures the hold towards the payee and makes it
 *       {@code SETTLED}. A capture the ledger refuses makes it {@code REJECTED}.
 *   <li>The last wrong code, or a code that expired, makes it {@code CANCELLED}.
 *   <li>{@code REJECTED} and {@code CANCELLED} release the hold. If the release does not reach the
 *       ledger, the hold expires there on its own.
 * </ol>
 *
 * <p>The ledger is called outside database transactions, with keys derived from the payment, so a
 * retry never moves money twice. Status changes are serialised per payment and numbered, so a
 * cancellation and a settlement cannot both follow the same status.
 */
@Service
public class OutgoingPayments {

  /** Where failures to release are logged. */
  private static final Logger LOG = LoggerFactory.getLogger(OutgoingPayments.class);

  /** The rails a customer may choose. */
  private static final Set<String> RAILS = Set.of("sepa-instant", "sepa-credit-transfer", "spei");

  /** Where payments are kept. */
  private final PaymentStore payments;

  /** account-service, by number. */
  private final AccountDirectory accounts;

  /** account-service, by id with owners. */
  private final AccountOwners owners;

  /** The ledger's holds. */
  private final LedgerHolds holds;

  /** Sends the one-time codes. */
  private final OneTimeCodeSender sender;

  /** Draws and binds the codes. */
  private final OneTimeCodes codes;

  /** The source of the codes' randomness. */
  private final RandomGenerator random;

  /** Lifetimes and attempts. */
  private final AuthorisationPolicy policy;

  /** Runs the changes of one payment in one transaction. */
  private final TransactionTemplate transactions;

  /** The source of instants. */
  private final Clock clock;

  /**
   * Creates the use cases.
   *
   * @param payments where payments are kept
   * @param accounts account-service, by number
   * @param owners account-service, by id with owners
   * @param holds the ledger's holds
   * @param sender sends the codes
   * @param codes draws and binds the codes
   * @param random the source of the codes' randomness
   * @param policy lifetimes and attempts
   * @param transactions runs the changes of one payment in one transaction
   * @param clock the source of instants
   */
  OutgoingPayments(
      PaymentStore payments,
      AccountDirectory accounts,
      AccountOwners owners,
      LedgerHolds holds,
      OneTimeCodeSender sender,
      OneTimeCodes codes,
      RandomGenerator random,
      AuthorisationPolicy policy,
      TransactionTemplate transactions,
      Clock clock) {
    this.payments = payments;
    this.accounts = accounts;
    this.owners = owners;
    this.holds = holds;
    this.sender = sender;
    this.codes = codes;
    this.random = random;
    this.policy = policy;
    this.transactions = transactions;
    this.clock = clock;
  }

  /**
   * Orders a payment, once per customer and Idempotency-Key.
   *
   * @param customer the customer
   * @param idempotencyKey their key
   * @param order what they ordered
   * @return the payment, and whether this call created it
   * @throws DomainException {@code unsupported_rail}, {@code invalid_account_identifier}, {@code
   *     idempotency_key_reused}, {@code debtor_account_not_found}, {@code currency_mismatch},
   *     {@code external_transfers_unavailable}, {@code same_account}, {@code
   *     creditor_account_closed}, {@code insufficient_funds}, {@code account_not_open}, {@code
   *     accounts_unavailable} or {@code ledger_unavailable}
   */
  public Ordered order(UUID customer, String idempotencyKey, PaymentOrder order) {
    if (!RAILS.contains(order.rail())) {
      throw PaymentFailures.unsupportedRail();
    }
    AccountIdentifier number =
        AccountIdentifiers.parse(
            order.creditorIdentifierKind(), order.creditorIdentifierValue(), "creditor.identifier");
    UUID id =
        UUID.nameUUIDFromBytes(
            ("payment:" + customer + ":" + idempotencyKey).getBytes(StandardCharsets.UTF_8));
    String hash = hash(order, number);
    PaymentRecord existing = payments.find(id).orElse(null);
    if (existing != null) {
      return new Ordered(replay(existing, hash), false);
    }
    OwnedAccount debtor =
        owners
            .findById(order.debtorAccountId())
            .filter(account -> account.customerId().equals(customer))
            .orElseThrow(PaymentFailures::debtorAccountNotFound);
    if (!debtor.currency().equals(order.amount().currency())) {
      throw PaymentFailures.currencyMismatch();
    }
    CreditedAccount creditor =
        accounts
            .findByNumber(number.value())
            .orElseThrow(PaymentFailures::externalTransfersUnavailable);
    if (creditor.accountId().equals(debtor.accountId())) {
      throw PaymentFailures.sameAccount();
    }
    if (!creditor.currency().equals(order.amount().currency())) {
      throw PaymentFailures.currencyMismatch();
    }
    if ("CLOSED".equals(creditor.status())) {
      throw PaymentFailures.creditorAccountClosed();
    }
    Instant now = now();
    Instant expiresAt = now.plus(policy.codeLifetime());
    String endToEndId = id.toString().replace("-", "");
    UUID hold =
        holds.place(
            "payment:" + id + ":hold",
            debtor.ledgerAccountId(),
            order.amount(),
            expiresAt.plus(policy.holdMargin()),
            endToEndId);
    OutgoingPayment payment =
        new OutgoingPayment(
            id,
            customer,
            hash,
            debtor,
            order.creditorName(),
            number,
            creditor,
            order.amount(),
            order.rail(),
            order.remittanceInformation(),
            endToEndId,
            hold,
            now);
    String code = codes.newCode(random);
    String binding = codes.bind(id, order.amount(), order.creditorName(), code);
    Boolean created =
        transactions.execute(
            status -> payments.create(payment, binding, expiresAt, policy.maxAttempts()));
    PaymentRecord stored = payments.find(id).orElseThrow();
    if (!Boolean.TRUE.equals(created)) {
      return new Ordered(replay(stored, hash), false);
    }
    sender.send(customer, code, order.amount(), order.creditorName());
    return new Ordered(stored, true);
  }

  /**
   * Reads one of a customer's payments, cancelling it first if its code expired.
   *
   * @param customer the customer
   * @param id the payment
   * @return the payment
   * @throws DomainException {@code payment_not_found}
   */
  public PaymentRecord find(UUID customer, UUID id) {
    return expireIfDue(owned(customer, id));
  }

  /**
   * Authorises a payment with the one-time code, then settles it.
   *
   * @param customer the customer
   * @param id the payment
   * @param method {@code OTP} or {@code PASSKEY}
   * @param otp the code entered, for {@code OTP}
   * @return the payment, {@code SETTLED}, {@code REJECTED} or {@code CANCELLED}
   * @throws DomainException {@code payment_not_found}, {@code payment_not_pending}, {@code
   *     authorisation_method_unavailable}, {@code invalid_otp} or {@code ledger_unavailable}
   */
  public PaymentRecord authorise(UUID customer, UUID id, String method, @Nullable String otp) {
    PaymentRecord payment = expireIfDue(owned(customer, id));
    if (PaymentRecord.VALIDATED.equals(payment.status())) {
      return settle(payment);
    }
    if (!PaymentRecord.PENDING_AUTHORISATION.equals(payment.status())) {
      throw PaymentFailures.notPending();
    }
    if (!"OTP".equals(method)) {
      throw PaymentFailures.methodUnavailable();
    }
    Attempt attempt =
        Objects.requireNonNull(transactions.execute(status -> attempt(id, otp == null ? "" : otp)));
    return switch (attempt) {
      case RIGHT -> settle(payments.find(id).orElseThrow());
      case WRONG ->
          throw PaymentFailures.invalidCode(payments.find(id).orElseThrow().attemptsLeft());
      case LAST_WRONG -> released(payments.find(id).orElseThrow());
      case NOT_PENDING -> throw PaymentFailures.notPending();
    };
  }

  /**
   * Checks a code under the payment's lock and records the attempt, and the status it leads to.
   *
   * @param id the payment
   * @param otp the code entered
   * @return what the attempt did
   */
  private Attempt attempt(UUID id, String otp) {
    payments.lock(id);
    PaymentRecord payment = payments.find(id).orElseThrow();
    if (!PaymentRecord.PENDING_AUTHORISATION.equals(payment.status())) {
      return Attempt.NOT_PENDING;
    }
    OutgoingPayment order = payment.order();
    boolean right =
        codes.matches(
            payment.authorisation().binding(), id, order.amount(), order.creditorName(), otp);
    Instant now = now();
    payments.recordAttempt(id, payment.authorisation().attempts() + 1, right, now);
    if (right) {
      payments.changeStatus(id, payment.changeNo() + 1, PaymentRecord.VALIDATED, null, now);
      return Attempt.RIGHT;
    }
    if (payment.attemptsLeft() > 1) {
      return Attempt.WRONG;
    }
    payments.changeStatus(
        id,
        payment.changeNo() + 1,
        PaymentRecord.CANCELLED,
        "The payment was cancelled after too many wrong codes",
        now);
    return Attempt.LAST_WRONG;
  }

  /**
   * Captures the hold of an authorised payment towards the payee and settles it. A capture the
   * ledger refuses rejects it and releases the funds; a ledger that does not answer leaves it
   * {@code VALIDATED}, and authorising again resumes here.
   *
   * @param payment a {@code VALIDATED} payment
   * @return the payment, {@code SETTLED} or {@code REJECTED}
   */
  private PaymentRecord settle(PaymentRecord payment) {
    OutgoingPayment order = payment.order();
    String status = PaymentRecord.SETTLED;
    String reason = null;
    try {
      holds.capture(
          order.holdId(),
          "payment:" + order.id() + ":capture",
          order.amount(),
          order.creditor().ledgerAccountId());
    } catch (DomainException refused) {
      if (refused.category() == ErrorCategory.UNAVAILABLE) {
        throw refused;
      }
      status = PaymentRecord.REJECTED;
      reason = "The payee's account cannot receive payments";
    }
    String reached = status;
    String why = reason;
    transactions.executeWithoutResult(tx -> {
      payments.lock(order.id());
      PaymentRecord current = payments.find(order.id()).orElseThrow();
      if (PaymentRecord.VALIDATED.equals(current.status())) {
        payments.changeStatus(order.id(), current.changeNo() + 1, reached, why, now());
      }
    });
    PaymentRecord settled = payments.find(order.id()).orElseThrow();
    return PaymentRecord.REJECTED.equals(settled.status()) ? released(settled) : settled;
  }

  /**
   * Cancels a payment whose code expired, if it still waits for it.
   *
   * @param payment the payment
   * @return the payment as it now stands
   */
  private PaymentRecord expireIfDue(PaymentRecord payment) {
    if (!PaymentRecord.PENDING_AUTHORISATION.equals(payment.status())
        || now().isBefore(payment.authorisation().expiresAt())) {
      return payment;
    }
    UUID id = payment.order().id();
    Boolean cancelled =
        transactions.execute(tx -> {
          payments.lock(id);
          PaymentRecord current = payments.find(id).orElseThrow();
          return PaymentRecord.PENDING_AUTHORISATION.equals(current.status())
              && payments.changeStatus(
                  id,
                  current.changeNo() + 1,
                  PaymentRecord.CANCELLED,
                  "The code expired before the payment was confirmed",
                  now());
        });
    PaymentRecord current = payments.find(id).orElseThrow();
    return Boolean.TRUE.equals(cancelled) ? released(current) : current;
  }

  /**
   * Releases the funds of a payment that will not settle. If the ledger does not answer, its hold
   * expires on its own.
   *
   * @param payment a cancelled or rejected payment
   * @return the same payment
   */
  private PaymentRecord released(PaymentRecord payment) {
    try {
      holds.release(payment.order().holdId());
    } catch (DomainException unavailable) {
      LOG.warn(
          "The hold of payment {} was not released; it expires in the ledger",
          payment.order().id(),
          unavailable);
    }
    return payment;
  }

  /**
   * Returns a payment of the customer.
   *
   * @param customer the customer
   * @param id the payment
   * @return it
   */
  private PaymentRecord owned(UUID customer, UUID id) {
    return payments
        .find(id)
        .filter(payment -> payment.order().customerId().equals(customer))
        .orElseThrow(PaymentFailures::paymentNotFound);
  }

  /**
   * Answers a repeated order with the payment it created, if it is the same order.
   *
   * @param existing the payment the key created
   * @param hash the repeated order's digest
   * @return the payment
   */
  private PaymentRecord replay(PaymentRecord existing, String hash) {
    if (!existing.order().requestHash().equals(hash)) {
      throw PaymentFailures.idempotencyKeyReused();
    }
    return expireIfDue(existing);
  }

  /**
   * Digests an order, to tell a repeat from another order under the same key.
   *
   * @param order the order
   * @param number the payee's number in wire format
   * @return SHA-256 in hex
   */
  private static String hash(PaymentOrder order, AccountIdentifier number) {
    String canonical =
        String.join(
            "\n",
            order.debtorAccountId().toString(),
            order.creditorName(),
            number.kind().name(),
            number.value(),
            Long.toString(order.amount().amountMinor()),
            order.amount().currency().getCurrencyCode(),
            order.rail(),
            Objects.toString(order.remittanceInformation(), ""));
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(canonical.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException unavailable) {
      throw new IllegalStateException("SHA-256 is not available", unavailable);
    }
  }

  /**
   * Returns now at the precision PostgreSQL keeps.
   *
   * @return now, truncated to microseconds
   */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }

  /** What an attempt at the code did. */
  private enum Attempt {
    /** The code was right; the payment is {@code VALIDATED}. */
    RIGHT,
    /** The code was wrong; attempts are left. */
    WRONG,
    /** The code was wrong for the last time; the payment is {@code CANCELLED}. */
    LAST_WRONG,
    /** The payment no longer waited for a code. */
    NOT_PENDING
  }

  /**
   * A payment as the customer orders it.
   *
   * @param debtorAccountId the account to pay from
   * @param creditorName the payee's name
   * @param creditorIdentifierKind {@code IBAN} or {@code CLABE}
   * @param creditorIdentifierValue the payee's account number
   * @param amount the amount
   * @param rail the rail chosen
   * @param remittanceInformation what it is for, if given
   */
  public record PaymentOrder(
      UUID debtorAccountId,
      String creditorName,
      String creditorIdentifierKind,
      String creditorIdentifierValue,
      Money amount,
      String rail,
      @Nullable String remittanceInformation) {}

  /**
   * The answer to an order.
   *
   * @param payment the payment
   * @param created whether this call created it, rather than repeating an earlier order
   */
  public record Ordered(PaymentRecord payment, boolean created) {}
}
