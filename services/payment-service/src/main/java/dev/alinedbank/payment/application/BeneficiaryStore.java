package dev.alinedbank.payment.application;

import dev.alinedbank.payment.domain.Beneficiary;
import java.util.List;
import java.util.UUID;

/** Where beneficiaries are kept. */
public interface BeneficiaryStore {

  /**
   * Lists a customer's beneficiaries.
   *
   * @param customer the customer
   * @return them, by name
   */
  List<Beneficiary> list(UUID customer);

  /**
   * Saves a beneficiary, unless the customer already saved that account.
   *
   * @param beneficiary the beneficiary
   * @return {@code true} if saved
   */
  boolean save(Beneficiary beneficiary);

  /**
   * Deletes one of a customer's beneficiaries.
   *
   * @param customer the customer
   * @param id the beneficiary
   * @return {@code true} if it existed
   */
  boolean delete(UUID customer, UUID id);
}
