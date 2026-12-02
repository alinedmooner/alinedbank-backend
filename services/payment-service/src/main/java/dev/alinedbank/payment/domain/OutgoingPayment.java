package dev.alinedbank.payment.domain;

import dev.alinedbank.platform.money.AccountIdentifier;
import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A payment as the customer ordered it, which never changes.
 *
 * @param id the payment, derived from the customer and their Idempotency-Key
 * @param customerId who ordered it
 * @param requestHash a digest of the order, to refuse the same key for another order
 * @param debtor the account paid from
 * @param creditorName the payee's name as given
 * @param creditorIdentifier the payee's account number
 * @param creditor the payee's AlinedBank account
 * @param amount the amount
 * @param rail the rail chosen
 * @param remittanceInformation what it is for, if given
 * @param endToEndId the ISO 20022 end-to-end identification
 * @param holdId the ledger hold that reserves the funds
 * @param createdAt when it was ordered
 */
public record OutgoingPayment(
    UUID id,
    UUID customerId,
    String requestHash,
    OwnedAccount debtor,
    String creditorName,
    AccountIdentifier creditorIdentifier,
    CreditedAccount creditor,
    Money amount,
    String rail,
    @Nullable String remittanceInformation,
    String endToEndId,
    UUID holdId,
    Instant createdAt) {}
