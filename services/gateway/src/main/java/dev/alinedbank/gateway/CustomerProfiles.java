package dev.alinedbank.gateway;

import java.util.Optional;

/** Who a signed-in customer is according to customer-service. */
@FunctionalInterface
interface CustomerProfiles {

  /**
   * Asks customer-service, with the customer's own access token.
   *
   * @param accessToken the customer's access token
   * @return their profile, or empty if customer-service gives none
   */
  Optional<CustomerProfile> profileOf(String accessToken);

  /**
   * A customer as customer-service describes them.
   *
   * @param id the customer, which the session takes from the token instead
   * @param displayName the name to greet them with
   * @param market {@code ES} or {@code MX}
   * @param status their status
   * @param locale their locale
   */
  record CustomerProfile(
      String id, String displayName, String market, String status, String locale) {}
}
