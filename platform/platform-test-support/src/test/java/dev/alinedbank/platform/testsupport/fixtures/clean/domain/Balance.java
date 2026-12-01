package dev.alinedbank.platform.testsupport.fixtures.clean.domain;

/**
 * Domain fixture that follows every rule: whole minor units, no framework types.
 *
 * @param amountMinor the balance in minor units
 */
public record Balance(long amountMinor) {}
