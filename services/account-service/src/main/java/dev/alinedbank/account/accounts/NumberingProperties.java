package dev.alinedbank.account.accounts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The bank's codes in each market, which every account number starts with.
 *
 * @param es the Spanish codes
 * @param mx the Mexican codes
 */
@Validated
@ConfigurationProperties("account.numbering")
public record NumberingProperties(@NotNull @Valid Spain es, @NotNull @Valid Mexico mx) {

  /**
   * Codes in Spain, assigned by the Banco de España.
   *
   * @param bankCode the entity's four digits
   * @param branchCode the branch's four digits
   */
  public record Spain(
      @NotNull @Pattern(regexp = "\\d{4}") String bankCode,
      @NotNull @Pattern(regexp = "\\d{4}") String branchCode) {}

  /**
   * Codes in Mexico, assigned by Banxico.
   *
   * @param bankCode the bank's three digits
   * @param plazaCode the plaza's three digits
   */
  public record Mexico(
      @NotNull @Pattern(regexp = "\\d{3}") String bankCode,
      @NotNull @Pattern(regexp = "\\d{3}") String plazaCode) {}
}
