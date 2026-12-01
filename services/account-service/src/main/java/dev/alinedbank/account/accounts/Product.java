package dev.alinedbank.account.accounts;

import dev.alinedbank.platform.money.AccountIdentifierKind;
import java.util.Currency;

/**
 * Something a customer can open: a current or savings account in one market.
 *
 * @param code the product's code, for example {@code ES_CURRENT}
 * @param type {@code CURRENT} or {@code SAVINGS}
 * @param displayName what customers see, for example {@code Current account}
 * @param marketCode the market, {@code ES} or {@code MX}
 * @param currency the market's currency
 * @param identifierKind the market's account numbers, IBAN or CLABE
 */
public record Product(
    String code,
    String type,
    String displayName,
    String marketCode,
    Currency currency,
    AccountIdentifierKind identifierKind) {}
