package dev.alinedbank.payment.application;

import dev.alinedbank.payment.domain.AccountIdentifiers;
import dev.alinedbank.payment.domain.Beneficiary;
import dev.alinedbank.payment.domain.PaymentFailures;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** A customer's saved beneficiaries. */
@Service
public class Beneficiaries {

  /** Where they are kept. */
  private final BeneficiaryStore store;

  /** The source of instants. */
  private final Clock clock;

  /**
   * Creates the use cases.
   *
   * @param store where beneficiaries are kept
   * @param clock the source of instants
   */
  Beneficiaries(BeneficiaryStore store, Clock clock) {
    this.store = store;
    this.clock = clock;
  }

  /**
   * Lists a customer's beneficiaries.
   *
   * @param customer the customer
   * @return them, by name
   */
  public List<Beneficiary> list(UUID customer) {
    return store.list(customer);
  }

  /**
   * Saves an account to pay again.
   *
   * @param customer the customer
   * @param name the payee's name
   * @param kind {@code IBAN} or {@code CLABE}
   * @param number the account number
   * @return the beneficiary
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_account_identifier} or
   *     {@code beneficiary_exists}
   */
  public Beneficiary save(UUID customer, String name, String kind, String number) {
    Beneficiary beneficiary =
        new Beneficiary(
            UUID.randomUUID(),
            customer,
            name,
            AccountIdentifiers.parse(kind, number, "identifier.value"),
            clock.instant().truncatedTo(ChronoUnit.MICROS));
    if (!store.save(beneficiary)) {
      throw PaymentFailures.beneficiaryExists();
    }
    return beneficiary;
  }

  /**
   * Deletes one of a customer's beneficiaries.
   *
   * @param customer the customer
   * @param id the beneficiary
   * @throws dev.alinedbank.platform.error.DomainException {@code beneficiary_not_found}
   */
  public void delete(UUID customer, UUID id) {
    if (!store.delete(customer, id)) {
      throw PaymentFailures.beneficiaryNotFound();
    }
  }
}
