/**
 * Money and account identifiers as immutable value objects.
 *
 * <p>Amounts are whole numbers of minor units ({@code long}) with an ISO 4217 currency, the same
 * shape the API uses ({@code {"amountMinor": 125050, "currency": "EUR"}}). Arithmetic is exact and
 * fails on overflow; rounding only happens where a rate is applied, and then it is banker's
 * rounding. Account identifiers are validated with their check digits on construction, so an {@link
 * dev.alinedbank.platform.money.Iban} or {@link dev.alinedbank.platform.money.Clabe} that exists is
 * always well formed.
 *
 * <p>The package has no framework dependency, so domain code in every service can use it.
 */
@NullMarked
package dev.alinedbank.platform.money;

import org.jspecify.annotations.NullMarked;
