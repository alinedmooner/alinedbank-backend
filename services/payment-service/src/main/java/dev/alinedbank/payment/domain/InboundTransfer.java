package dev.alinedbank.payment.domain;

import dev.alinedbank.platform.money.Money;
import org.jspecify.annotations.Nullable;

/**
 * A credit transfer another bank sent through a rail to one of this bank's accounts (the essentials
 * of an ISO 20022 pacs.008).
 *
 * @param messageId the rail's identifier of the message, unique per scheme; retries repeat it
 * @param scheme the rail
 * @param creditorIdentifier the beneficiary's account number (IBAN or CLABE)
 * @param amount the amount, as sent
 * @param debtorName who sent the money
 * @param debtorIdentifier the sender's account number, if given
 * @param remittanceInformation what the payment is for, if given
 */
public record InboundTransfer(
    String messageId,
    Scheme scheme,
    String creditorIdentifier,
    Money amount,
    String debtorName,
    @Nullable String debtorIdentifier,
    @Nullable String remittanceInformation) {}
