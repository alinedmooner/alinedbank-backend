package dev.alinedbank.customer.onboarding;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * Who the customer says they are.
 *
 * @param firstName first name
 * @param lastName last names
 * @param dateOfBirth date of birth
 * @param nationality ISO 3166-1 alpha-2
 * @param taxId DNI or NIE in Spain, CURP in Mexico; upper case without spaces
 * @param address where they live; its country chooses their market
 */
record PersonalDetails(
    String firstName,
    String lastName,
    LocalDate dateOfBirth,
    String nationality,
    String taxId,
    Address address) {

  /**
   * An address.
   *
   * @param line1 street and number
   * @param line2 the rest, if any
   * @param city city
   * @param postalCode postal code
   * @param region province or state, if any
   * @param country ISO 3166-1 alpha-2
   */
  record Address(
      String line1,
      @Nullable String line2,
      String city,
      String postalCode,
      @Nullable String region,
      String country) {}
}
