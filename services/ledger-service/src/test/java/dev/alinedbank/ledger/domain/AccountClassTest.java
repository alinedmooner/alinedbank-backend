package dev.alinedbank.ledger.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Assets and expenses grow with debits; liabilities, equity and income grow with credits. */
class AccountClassTest {

  @Test
  void eachClassHasItsNormalSide() {
    assertThat(AccountClass.ASSET.normalSide()).isEqualTo(Side.DEBIT);
    assertThat(AccountClass.EXPENSE.normalSide()).isEqualTo(Side.DEBIT);
    assertThat(AccountClass.LIABILITY.normalSide()).isEqualTo(Side.CREDIT);
    assertThat(AccountClass.EQUITY.normalSide()).isEqualTo(Side.CREDIT);
    assertThat(AccountClass.INCOME.normalSide()).isEqualTo(Side.CREDIT);
  }

  @Test
  void anEntryOnTheNormalSideIncreasesTheBalance() {
    assertThat(AccountClass.LIABILITY.increasesWith(Side.CREDIT)).isTrue();
    assertThat(AccountClass.LIABILITY.increasesWith(Side.DEBIT)).isFalse();
    assertThat(AccountClass.ASSET.increasesWith(Side.DEBIT)).isTrue();
  }

  @Test
  void eachSideHasItsOpposite() {
    assertThat(Side.DEBIT.opposite()).isEqualTo(Side.CREDIT);
    assertThat(Side.CREDIT.opposite()).isEqualTo(Side.DEBIT);
    assertThat(Side.fromCode("D")).isEqualTo(Side.DEBIT);
    assertThat(Side.CREDIT.code()).isEqualTo("C");
    assertThatThrownBy(() -> Side.fromCode("X")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void anAccountWithoutOwnerBelongsToTheBank() {
    LedgerAccount nostro =
        new LedgerAccount(
            UUID.randomUUID(),
            "EUR.NOSTRO",
            "NOSTRO",
            AccountClass.ASSET,
            Currency.getInstance("EUR"),
            null,
            0,
            AccountStatus.OPEN);
    LedgerAccount customer =
        new LedgerAccount(
            UUID.randomUUID(),
            "CUS.1",
            "CUSTOMER",
            AccountClass.LIABILITY,
            Currency.getInstance("EUR"),
            UUID.randomUUID(),
            0,
            AccountStatus.OPEN);

    assertThat(nostro.isSystemAccount()).isTrue();
    assertThat(customer.isSystemAccount()).isFalse();
  }
}
