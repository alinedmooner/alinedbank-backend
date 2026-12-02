package dev.alinedbank.payment.domain;

import dev.alinedbank.platform.money.AccountIdentifier;
import java.time.Instant;
import java.util.UUID;

/**
 * An account a customer saved to pay again.
 *
 * @param id its identifier
 * @param customerId the customer who saved it
 * @param name the name the customer gave the payee
 * @param identifier the payee's account number
 * @param createdAt when it was saved
 */
public record Beneficiary(
    UUID id, UUID customerId, String name, AccountIdentifier identifier, Instant createdAt) {}
